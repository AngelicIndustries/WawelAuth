import com.gtnewhorizons.gtnhgradle.GTNHGradlePlugin
import com.gtnewhorizons.retrofuturagradle.MinecraftExtension
import com.gtnewhorizons.retrofuturagradle.mcp.ExtractDependencyATsTask
import com.gtnewhorizons.retrofuturagradle.mcp.ReobfuscatedJar
import net.darkhax.curseforgegradle.CurseForgeGradlePlugin
import net.darkhax.curseforgegradle.TaskPublishCurseForge
import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.provider.ListProperty
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.specs.Specs
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.tasks.Jar
import org.gradle.language.jvm.tasks.ProcessResources
import xyz.wagyourtail.jvmdg.gradle.task.DowngradeJar
import java.security.MessageDigest
import java.io.DataInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

val angelicMavenName = "Angelic Maven"
val angelicMavenUrl = uri("https://maven.angelic.industries/releases")

fun wawelProp(name: String): String? = providers.gradleProperty(name).orNull?.trim()?.takeIf { it.isNotEmpty() }

fun projectVersionString(): String = project.version.toString()

fun slimVersion(): String = "${projectVersionString()}-slim"

val configuredCurseForgeProjectId = wawelProp("curseForgeProjectId").orEmpty()
val configuredCurseForgeRelations = wawelProp("curseForgeRelations").orEmpty()
val configuredMinecraftVersion = wawelProp("minecraftVersion") ?: "1.7.10"
val configuredUsesMixins = wawelProp("usesMixins")?.equals("true", ignoreCase = true) == true

fun RepositoryHandler.keepAngelicMavenFirst() {
    fun currentAngelicRepo(): MavenArtifactRepository? = withType(MavenArtifactRepository::class.java)
        .firstOrNull { it.url == angelicMavenUrl || it.name == angelicMavenName }

    fun promoteAngelicRepo() {
        val angelicRepo = currentAngelicRepo() ?: maven {
            name = angelicMavenName
            url = angelicMavenUrl
        }
        if (firstOrNull() !== angelicRepo) {
            remove(angelicRepo)
            addFirst(angelicRepo)
        }
    }

    promoteAngelicRepo()
    whenObjectAdded {
        promoteAngelicRepo()
    }
}

gradle.allprojects {
    repositories.keepAngelicMavenFirst()
    buildscript.repositories.keepAngelicMavenFirst()
}

extensions.findByType<GTNHGradlePlugin.GTNHExtension>()
    ?.configuration
    ?.curseForgeProjectId = ""

tasks.withType<JavaExec>().configureEach {
    if (name.startsWith("runServer")) {
        // WawelAuth GUI stack is client-only. Strip these from dedicated-server
        // runtime right before launch (GTNH setup appends classpath later).
        doFirst("wawelauthStripClientOnlyMods") {
            classpath = classpath.filter { file ->
                val n = file.name
                !n.contains("ModularUI2", ignoreCase = true) && !n.contains("Baubles-Expanded", ignoreCase = true) && !n.contains("angelica", ignoreCase = true)
            }
        }
    }
}

// RFG prepares runObfClient's mod folder under run/obfuscated, but launches it
// with run/client as the game directory. Keep the obfuscated test instance
// isolated from the deobfuscated runs and preserve manually staged compat mods.
val obfuscatedRunDirectory = layout.projectDirectory.dir("run/obfuscated")
val obfuscatedExtraModsDirectory = layout.projectDirectory.dir("run/obfuscated-extra-mods")

tasks.named<Copy>("prepareObfModsFolder").configure {
    from(obfuscatedExtraModsDirectory)
}

tasks.named<JavaExec>("runObfClient").configure {
    workingDir(obfuscatedRunDirectory)
    doFirst("wawelAuthUseObfuscatedRunDirectory") {
        val launchArgs = (args ?: emptyList()).toMutableList()
        val gameDirFlag = launchArgs.indexOf("--gameDir")
        if (gameDirFlag >= 0 && gameDirFlag + 1 < launchArgs.size) {
            launchArgs[gameDirFlag + 1] = obfuscatedRunDirectory.asFile.absolutePath
        }
        setArgs(launchArgs)
    }
}

val minecraftExtension = project.extensions.getByType(MinecraftExtension::class.java)
val useDependencyAccessTransformers = minecraftExtension.useDependencyAccessTransformers

tasks.named<ExtractDependencyATsTask>("extractDependencyATs").configure {
    // RFG's default onlyIf captures the whole minecraft extension, which can
    // make config-cache serialization trip over unrelated dependency misses.
    enabled = useDependencyAccessTransformers.getOrElse(false)
    setOnlyIf(Specs.satisfyAll())
}

val sqliteJdbcVersion = wawelProp("sqliteJdbcVersion") ?: "3.53.1.0"
val bouncyCastleVersion = wawelProp("bouncyCastleVersion") ?: "1.84"

val reobfJar = tasks.named<Jar>("reobfJar")
val baseJar = tasks.named<Jar>("jar")
// Forge loads one set of remapped classes. Extra versioned copies would also bypass
// the CurseForge exclusions below. Keep the native output for standalone checks.
tasks.withType<DowngradeJar>().configureEach {
    multiReleaseOriginal.set(false)
    multiReleaseVersions.set(emptySet())
}
val shadedDevJar by lazy { tasks.named<Jar>("shadeDowngradedApi") }

// The default Maven artifacts must be self-contained: downstream RFG runs put
// the dev artifact directly on the launch classpath, where DepLoader is not a
// reliable substitute for Gradle runtime dependencies. Keep the lightweight
// DepLoader artifacts available behind explicit slim classifiers.
reobfJar.configure {
    archiveClassifier.set("slim")
}
afterEvaluate {
    shadedDevJar.configure {
        archiveClassifier.set("slim-dev")
    }
}
// addon.gradle.kts is evaluated before dependencies.gradle, so create these
// custom configurations here and let dependencies.gradle populate them later.
val depLoaderBootstrap = configurations.maybeCreate("deploader")
val fatImplementation = configurations.maybeCreate("fatImplementation")
val androidNatives = configurations.maybeCreate("androidNatives").apply {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val sourceSets = extensions.getByType<SourceSetContainer>()
val mainSourceSet = sourceSets.named("main").get()
val curseForgeReplacementSourceSet = sourceSets.create("curseforgeReplacement") {
    java.srcDir("src/curseforge/java")
    resources.setSrcDirs(emptyList<String>())
    compileClasspath = mainSourceSet.compileClasspath + mainSourceSet.output
    runtimeClasspath = output + compileClasspath
}

tasks.named<JavaCompile>(curseForgeReplacementSourceSet.compileJavaTaskName).configure {
    // This empty distribution stub is inserted after the main jar has been downgraded.
    options.release.set(8)
    options.encoding = "UTF-8"
    options.annotationProcessorPath = files()
}

val curseForgeReplacementJar = tasks.register<Jar>("curseForgeReplacementJar") {
    dependsOn(tasks.named(curseForgeReplacementSourceSet.classesTaskName))
    archiveClassifier.set("curseforge-replacement-dev")
    from(curseForgeReplacementSourceSet.output.classesDirs) {
        include("industries/angelic/wawelauth/wawelclient/ClientStartupExtensions.class")
    }
}

val curseForgeLangDirectory = layout.buildDirectory.dir(
    "generated/curseforgeResources/assets/wawelauth/lang",
)
val generateCurseForgeLang = tasks.register<Sync>("generateCurseForgeLang") {
    from(layout.projectDirectory.dir("src/main/resources/assets/wawelauth/lang")) {
        include("**/*.lang")
        filter { line: String ->
            line.takeUnless { it.startsWith("wawelauth.gui.launcher_import.") }
        }
    }
    into(curseForgeLangDirectory)
    filteringCharset = "UTF-8"
}

val curseForgeJar = tasks.register<Jar>("curseForgeJar") {
    group = "build"
    description = "Builds the CurseForge dev jar without launcher account import."
    notCompatibleWithConfigurationCache("Repackages the dev jar with a distribution-specific class.")

    dependsOn(shadedDevJar, curseForgeReplacementJar, generateCurseForgeLang)
    archiveBaseName.set(baseJar.flatMap { it.archiveBaseName })
    archiveVersion.set(providers.provider { projectVersionString() })
    archiveClassifier.set("curseforge-dev")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    manifest {
        attributes(
            "FMLCorePluginContainsFMLMod" to "true",
            "FMLCorePlugin" to "${wawelProp("modGroup")}.core.EarlyMixinLoader",
            "TweakClass" to "org.spongepowered.asm.launch.MixinTweaker",
            "MixinConfigs" to "mixins.${wawelProp("modId")}.json",
            "ForceLoadAsMod" to "true",
            "Multi-Release" to "true",
        )
    }

    from(shadedDevJar.flatMap { it.archiveFile }.map { zipTree(it) }) {
        exclude(
            "META-INF/MANIFEST.MF",
            "assets/wawelauth/lang/**/*.lang",
            "industries/angelic/wawelauth/client/gui/LauncherImportPrompt*.class",
            "industries/angelic/wawelauth/wawelclient/LauncherImportProfile*.class",
            "industries/angelic/wawelauth/wawelclient/ClientStartupExtensions.class",
            "industries/angelic/wawelauth/wawelclient/LauncherAccountImport.class",
            "industries/angelic/wawelauth/wawelclient/LauncherAccountImport\$*.class",
            "industries/angelic/wawelauth/wawelclient/LauncherImportSuppression.class",
            "industries/angelic/wawelauth/wawelclient/LauncherImportSuppression\$*.class",
            "industries/angelic/wawelauth/wawelclient/LauncherImportConfig.class",
        )
    }
    from(curseForgeReplacementJar.flatMap { it.archiveFile }.map { zipTree(it) }) {
        exclude("META-INF/MANIFEST.MF")
        include("industries/angelic/wawelauth/wawelclient/ClientStartupExtensions.class")
    }
    from(curseForgeLangDirectory) {
        into("assets/wawelauth/lang")
    }
}

val reobfCurseForgeJar = tasks.named<ReobfuscatedJar>("reobfCurseForgeJar") {
    archiveClassifier.set("curseforge-slim")
    getExtraSrgFiles().from(layout.buildDirectory.file("tmp/mixins/mixins.srg"))
}

tasks.named<ProcessResources>("processResources").configure {
    notCompatibleWithConfigurationCache("Expands generated dependency versions and embeds the DepLoader bootstrap.")
    inputs.property("bouncyCastleVersion", bouncyCastleVersion)
    inputs.property("sqliteJdbcVersion", sqliteJdbcVersion)
    filesMatching("META-INF/wawelauth_dependencies.json") {
        expand(
            "bouncyCastleVersion" to bouncyCastleVersion,
            "sqliteJdbcVersion" to sqliteJdbcVersion,
        )
    }
    filesMatching("META-INF/wawelauth-sqlite.properties") {
        expand("sqliteJdbcVersion" to sqliteJdbcVersion)
    }
    from(providers.provider { configurations.getByName("jvmdgApiForJava8").map(::zipTree) }) {
        include("LICENSE.md", "license/LGPLv2.1.md")
        into("META-INF/licenses/JvmDowngrader")
    }
    // DepLoader's small bootstrap jar is embedded; FalsePatternLib itself is
    // neither bundled nor required as an installed mod.
    from(depLoaderBootstrap) {
        rename { "fplib_deploader.jar" }
    }
}

fun Jar.configureFatJar(sourceJar: TaskProvider<out Jar>, classifier: String) {
    group = "build"
    description = if (classifier.isEmpty()) {
        "Builds the fully bundled default jar."
    } else {
        "Builds a fully bundled $classifier jar."
    }
    notCompatibleWithConfigurationCache("Unpacks runtime dependencies into a distribution jar.")

    dependsOn(sourceJar)

    archiveBaseName.set(baseJar.flatMap { it.archiveBaseName })
    archiveVersion.set(providers.provider { projectVersionString() })
    archiveClassifier.set(classifier)
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    from(sourceJar.flatMap { it.archiveFile }.map { zipTree(it) }) {
        exclude(
            "META-INF/MANIFEST.MF",
            "META-INF/wawelauth_dependencies.json",
        )
    }
    from(providers.provider { fatImplementation.map(::zipTree) }) {
        exclude(
            "META-INF/BC*.DSA",
            "META-INF/BC*.RSA",
            "META-INF/BC*.SF",
            "META-INF/MANIFEST.MF",
            "META-INF/versions/**/module-info.class",
        )
    }

    manifest {
        attributes(
            "FMLCorePluginContainsFMLMod" to "true",
            "FMLCorePlugin" to "${wawelProp("modGroup")}.core.EarlyMixinLoader",
            "TweakClass" to "org.spongepowered.asm.launch.MixinTweaker",
            "MixinConfigs" to "mixins.${wawelProp("modId")}.json",
            "ForceLoadAsMod" to "true",
            "Multi-Release" to "true",
        )
    }
}

val fatJar = tasks.register<Jar>("fatJar") {
    configureFatJar(reobfJar, "")
}

val fatDevJar = tasks.register<Jar>("fatDevJar") {
    configureFatJar(shadedDevJar, "dev")
}

val curseForgeFatJar = tasks.register<Jar>("curseForgeFatJar") {
    configureFatJar(reobfCurseForgeJar, "curseforge")
    description = "Builds the fully bundled default CurseForge jar without launcher account import."
}

val androidJar = tasks.register<Jar>("androidJar") {
    group = "build"
    description = "Builds the full-featured slim jar with embedded Android SQLite natives."
    notCompatibleWithConfigurationCache("Repackages the slim jar with Android native resources.")
    dependsOn(reobfJar)
    archiveBaseName.set(baseJar.flatMap { it.archiveBaseName })
    archiveVersion.set(providers.provider { projectVersionString() })
    archiveClassifier.set("android")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    from(reobfJar.flatMap { it.archiveFile }.map { zipTree(it) }) {
        exclude("META-INF/MANIFEST.MF")
    }
    from(providers.provider { androidNatives.map(::zipTree) }) {
        include("org/sqlite/native/Linux-Android/**")
    }
    manifest {
        attributes(
            "FMLCorePluginContainsFMLMod" to "true",
            "FMLCorePlugin" to "${wawelProp("modGroup")}.core.EarlyMixinLoader",
            "TweakClass" to "org.spongepowered.asm.launch.MixinTweaker",
            "MixinConfigs" to "mixins.${wawelProp("modId")}.json",
            "ForceLoadAsMod" to "true",
            "Multi-Release" to "true",
        )
    }
}

tasks.named("assemble").configure {
    dependsOn(fatJar, fatDevJar, reobfCurseForgeJar, curseForgeFatJar, androidJar)
}

fun replaceOutgoingJar(configurationName: String, jarTask: TaskProvider<out Jar>) {
    configurations.named(configurationName).configure {
        outgoing.artifacts.clear()
        outgoing.artifact(jarTask)
    }
}

// GTNH sets the outgoing variants to the downgraded jar after evaluating
// this script. Publish the self-contained variants by default on Java 8+.
afterEvaluate {
    replaceOutgoingJar("apiElements", fatDevJar)
    replaceOutgoingJar("runtimeElements", fatDevJar)
    replaceOutgoingJar("reobfElements", fatJar)
    extensions.findByType(PublishingExtension::class.java)?.publications
        ?.withType(MavenPublication::class.java)?.configureEach {
            artifact(reobfJar)
            artifact(shadedDevJar)
        }
}

// Check the actual release artifacts, including the stub added after downgrading.
val verifyLegacyBytecode = tasks.register("verifyLegacyBytecode") {
    group = "verification"
    description = "Checks Java 8 bytecode, optional library boundaries and JVM Downgrader notices in the mod distributions."
    val jars = listOf(fatJar, fatDevJar, reobfJar, shadedDevJar, androidJar, reobfCurseForgeJar, curseForgeFatJar)
    val archives = files(jars.map { it.flatMap { task -> task.archiveFile } })
    inputs.files(archives)
    doLast {
        for (file in archives) {
            ZipFile(file).use { zip ->
                check(zip.getEntry("META-INF/licenses/JvmDowngrader/license/LGPLv2.1.md") != null) {
                    "Missing JVM Downgrader license in ${file.name}"
                }
                for (entry in zip.entries()) {
                    val name = entry.name
                    if (!name.endsWith(".class")) continue
                    if (!name.contains("industries/angelic/wawelauth/") && !name.contains("wawelauth/xyz/")) continue
                    val version = zip.getInputStream(entry).use { input ->
                        val header = DataInputStream(input)
                        check(header.readInt() == 0xCAFEBABE.toInt()) { "Invalid class file $name" }
                        header.readUnsignedShort() // minor
                        val major = header.readUnsignedShort()
                        val body = String(header.readBytes(), StandardCharsets.ISO_8859_1)
                        check("com/cleanroommc/modularui/" !in body && "com.cleanroommc.modularui." !in body) {
                            "Unexpected ModularUI reference in ${file.name}: $name"
                        }
                        if ("/compat/angellib/" !in name) {
                            // The early loader checks a resource name without linking the optional API.
                            val symbols = body.replace("industries/angelic/angellib/core/EarlyMixinLoader.class", "")
                            check("industries/angelic/angellib/" !in symbols && "industries.angelic.angellib." !in symbols) {
                                "AngelLib reference outside the optional adapter in ${file.name}: $name"
                            }
                        }
                        major
                    }
                    check(version <= 52 && !name.startsWith("META-INF/versions/")) {
                        "Unexpected class in ${file.name}: $name (version $version)"
                    }
                }
            }
        }
    }
}

val verifyDistributionJars = tasks.register("verifyDistributionJars") {
    group = "verification"
    description = "Verifies bundled, slim, and full-featured Android distributions."
    notCompatibleWithConfigurationCache("Scans distribution jar contents.")
    dependsOn(fatJar, fatDevJar, reobfJar, shadedDevJar, androidJar)
    inputs.files(
        fatJar.flatMap { it.archiveFile },
        fatDevJar.flatMap { it.archiveFile },
        reobfJar.flatMap { it.archiveFile },
        shadedDevJar.flatMap { it.archiveFile },
        androidJar.flatMap { it.archiveFile },
    )

    doLast {
        val dependencyDescriptor = "META-INF/wawelauth_dependencies.json"
        val bundledEntries = listOf(
            "org/sqlite/JDBC.class",
            "org/bouncycastle/jce/provider/BouncyCastleProvider.class",
            "com/eatthepath/otp/TimeBasedOneTimePasswordGenerator.class",
            "com/google/zxing/qrcode/QRCodeWriter.class",
        )

        fun entriesOf(archive: File): Set<String> = ZipFile(archive).use { zip ->
            buildSet {
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    add(entries.nextElement().name)
                }
            }
        }

        listOf(fatJar.get(), fatDevJar.get()).forEach { task ->
            val archive = task.archiveFile.get().asFile
            val entries = entriesOf(archive)
            bundledEntries.forEach { required ->
                check(required in entries) { "Bundled archive ${archive.name} is missing $required" }
            }
            listOf("arm", "aarch64", "x86", "x86_64").forEach { arch ->
                val native = "org/sqlite/native/Linux-Android/$arch/libsqlitejdbc.so"
                check(native in entries) { "Bundled archive ${archive.name} is missing $native" }
            }
            check(dependencyDescriptor !in entries) {
                "Bundled archive ${archive.name} still contains $dependencyDescriptor"
            }
        }

        listOf(reobfJar.get(), shadedDevJar.get(), androidJar.get()).forEach { task ->
            val archive = task.archiveFile.get().asFile
            val entries = entriesOf(archive)
            check(dependencyDescriptor in entries) {
                "Slim archive ${archive.name} is missing $dependencyDescriptor"
            }
            check("fplib_deploader.jar" in entries && "com/falsepattern/deploader/DependencyLoaderImpl.class" !in entries) {
                "Slim archive ${archive.name} must expose the loader API only through the embedded bootstrap jar"
            }
            ZipFile(archive).use { zip ->
                val descriptor = zip.getInputStream(zip.getEntry(dependencyDescriptor))
                    .bufferedReader().use { it.readText() }
                check("org.xerial:sqlite-jdbc:" !in descriptor) {
                    "Slim archive ${archive.name} must load SQLite through the programmatic API"
                }
                val versionEntry = zip.getEntry("META-INF/wawelauth-sqlite.properties")
                check(versionEntry != null) { "Slim archive ${archive.name} is missing its SQLite version" }
                val version = java.util.Properties().apply {
                    zip.getInputStream(versionEntry).use { load(it) }
                }
                check(version.getProperty("version") == sqliteJdbcVersion) {
                    "Slim archive ${archive.name} has an incorrect SQLite version"
                }
            }
            bundledEntries.forEach { forbidden ->
                check(forbidden !in entries) { "Slim archive ${archive.name} unexpectedly contains $forbidden" }
            }
        }

        val androidArchive = androidJar.get().archiveFile.get().asFile
        val androidEntries = entriesOf(androidArchive)
        listOf("arm", "aarch64", "x86", "x86_64").forEach { arch ->
            val native = "org/sqlite/native/Linux-Android/$arch/libsqlitejdbc.so"
            check(native in androidEntries) { "Android archive ${androidArchive.name} is missing $native" }
        }
        ZipFile(androidArchive).use { android ->
            ZipFile(reobfJar.get().archiveFile.get().asFile).use { slim ->
                // Preserve the unrestricted implementation and its UI, not the CurseForge replacements.
                listOf(
                    "industries/angelic/wawelauth/wawelclient/ClientStartupExtensions.class",
                    "industries/angelic/wawelauth/wawelclient/LauncherAccountImport.class",
                    "assets/wawelauth/lang/en_US.lang",
                    dependencyDescriptor,
                ).forEach { name ->
                    check(name in androidEntries) { "Android archive ${androidArchive.name} is missing $name" }
                    check(android.getInputStream(android.getEntry(name)).readBytes().contentEquals(
                        slim.getInputStream(slim.getEntry(name)).readBytes(),
                    )) { "Android archive changed unrestricted slim entry $name" }
                }
            }
        }
    }
}

val verifyCurseForgeJars = tasks.register("verifyCurseForgeJars") {
    group = "verification"
    description = "Verifies CurseForge jars contain no launcher account import implementation."
    notCompatibleWithConfigurationCache("Scans distribution jars for forbidden classes and string markers.")
    dependsOn(reobfCurseForgeJar, curseForgeFatJar)
    inputs.files(reobfCurseForgeJar.flatMap { it.archiveFile }, curseForgeFatJar.flatMap { it.archiveFile })

    doLast {
        val forbiddenEntryFragments = listOf(
            "LauncherAccountImport",
            "LauncherImportPrompt",
            "LauncherImportProfile",
            "LauncherImportSuppression",
            "LauncherImportConfig",
        )
        val forbiddenMarkers = listOf(
            "LauncherAccountImport",
            "LauncherImportPrompt",
            "LauncherImportProfile",
            "LauncherImportSuppression",
            "[launcher-import]",
            "Imported launcher session",
            "launcher session",
            "launcherSession",
            "launcher_import_suppression",
            "wawelauth.gui.launcher_import",
        )

        listOf(reobfCurseForgeJar.get().archiveFile.get().asFile, curseForgeFatJar.get().archiveFile.get().asFile)
            .forEach { archive ->
                ZipFile(archive).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (forbiddenEntryFragments.any(entry.name::contains)) {
                            throw IllegalStateException(
                                "CurseForge archive ${archive.name} contains forbidden entry ${entry.name}",
                            )
                        }
                        val shouldScan = entry.name.startsWith("industries/angelic/wawelauth/") ||
                            entry.name.startsWith("assets/wawelauth/lang/")
                        if (entry.isDirectory || !shouldScan) {
                            continue
                        }
                        val content = String(zip.getInputStream(entry).readBytes(), StandardCharsets.ISO_8859_1)
                        val marker = forbiddenMarkers.firstOrNull(content::contains)
                        if (marker != null) {
                            throw IllegalStateException(
                                "CurseForge archive ${archive.name} contains forbidden marker '$marker' in ${entry.name}",
                            )
                        }
                    }
                }
            }
    }
}

// Compile the shared picker a second time without the mod, toolkits, game or annotation processors.
val compilePortablePicker = tasks.register<JavaCompile>("compilePortablePicker") {
    source(mainSourceSet.java.matching {
        include("industries/angelic/wawelauth/client/picker/**")
        include("industries/angelic/wawelauth/wawelclient/data/AccountStatus.java")
    })
    classpath = files()
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portablePicker"))
}

val compilePortableForms = tasks.register<JavaCompile>("compilePortableForms") {
    source(mainSourceSet.java.matching {
        include("industries/angelic/wawelauth/client/auth/**")
        include("industries/angelic/wawelauth/wawelclient/LoginMethod.java")
        include("industries/angelic/wawelauth/wawelcore/data/AccountActions.java")
        include("industries/angelic/wawelauth/wawelcore/config/RegistrationPolicy.java")
    })
    classpath = files()
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableForms"))
}

// Compile against the native JDK. Only distributed jars need downlevel bytecode.
val compilePortableIdentity = tasks.register<JavaCompile>("compilePortableIdentity") {
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth"
        include("$root/api/skin/SkinPart.java")
        include("$root/wawelcore/data/**")
        include("$root/wawelcore/storage/*DAO.java")
        include("$root/wawelcore/identity/**")
        include("$root/wawelcore/admission/**")
        include("$root/wawelcore/crypto/PasswordHasher.java")
        for (name in listOf("FallbackServer", "FallbackServersConfig", "LocalConfig", "RegistrationPolicy")) {
            include("$root/wawelcore/config/$name.java")
        }
        for (name in listOf("IPlayerCapeState", "SkinPartFlags", "SkinPartLayout")) {
            include("$root/wawelcore/skin/$name.java")
        }
        for (name in listOf("Base64Decoding", "BundledAssets", "HexUtil", "ProviderEndpoint", "StringUtil", "NetworkAddress")) {
            include("$root/wawelcore/util/$name.java")
        }
        include("$root/wawelnet/BinaryResponse.java")
        include("$root/wawelnet/CertificateExpiry.java")
    })
    classpath = files()
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableIdentity"))
}

// The wire format only needs the shared identity classes and Gson. Keep
// the host and server implementation off the protocol classpath.
val portableGson = configurations.detachedConfiguration(dependencies.create("com.google.code.gson:gson:2.2.4"))
val compilePortableProtocol = tasks.register<JavaCompile>("compilePortableProtocol") {
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth/wawelcore"
        include("$root/ping/**", "$root/session/**", "$root/util/JsonUtil.java")
    })
    classpath = files(compilePortableIdentity, portableGson)
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableProtocol"))
}

// Optional host adapter. The ordinary mod build never needs a Velocity distribution.
val velocityDistribution = providers.gradleProperty("velocityJar").map { file(it) }
val velocitySqlite = configurations.detachedConfiguration(dependencies.create("org.xerial:sqlite-jdbc:$sqliteJdbcVersion"))
velocitySqlite.isTransitive = false
val compileVelocity = tasks.register<JavaCompile>("compileVelocity") {
    source(fileTree("src/velocity/java"))
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth/wawelcore"
        include("$root/admission/**", "$root/session/**", "$root/ping/**")
        for (name in listOf(
            "WawelCore", "identity/ServerNames", "identity/ProxyRoster", "config/FallbackServer",
            "config/RegistrationPolicy", "data/AccountActions", "data/ProfileProperty", "data/UuidUtil",
            "storage/sqlite/SqliteDatabase", "storage/sqlite/SqliteServerNames", "util/Base64Decoding",
            "util/HexUtil", "util/JsonUtil", "util/ProviderEndpoint", "util/StringUtil",
        )) include("$root/$name.java")
    })
    val distribution = velocityDistribution.orNull
    classpath = files(distribution, velocitySqlite)
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("velocityClasses"))
    doFirst {
        val jar = distribution ?: error("Supply -PvelocityJar=/path/to/velocity-4.2.0-30.jar")
        val digest = MessageDigest.getInstance("SHA-256").digest(jar.readBytes()).joinToString("") { "%02x".format(it) }
        check(digest == "35a5596a5468a035d8a32c8de5ebb0dc6b8d8f0cc3ff5169d514aca762af8aa8") {
            "Expected the reviewed Velocity 4.2.0 build 30 distribution"
        }
    }
}

val velocityJUnit = configurations.detachedConfiguration(dependencies.create("junit:junit:4.13.2"))
val compileVelocityTests = tasks.register<JavaCompile>("compileVelocityTests") {
    source(fileTree("src/velocityTest/java"))
    classpath = files(compileVelocity, velocityDistribution, velocityJUnit)
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("velocityTests"))
}

val testVelocity = tasks.register<Test>("testVelocity") {
    group = "verification"
    testClassesDirs = files(compileVelocityTests)
    classpath = files(compileVelocityTests, compileVelocity, velocityDistribution, velocityJUnit, velocitySqlite)
    useJUnit()
}

val velocityJar = tasks.register<Jar>("velocityJar") {
    dependsOn(testVelocity)
    group = "build"
    description = "Builds the standalone Velocity plugin against -PvelocityJar=<Velocity distribution>."
    archiveBaseName.set("wawelauth-velocity")
    archiveVersion.set(projectVersionString())
    destinationDirectory.set(layout.buildDirectory.dir("velocity"))
    from(compileVelocity.flatMap { it.destinationDirectory }) { include("industries/**/*.class") }
    from("src/velocity/resources") { expand("version" to projectVersionString()) }
    from(zipTree(velocitySqlite.singleFile)) {
        include("org/sqlite/**", "META-INF/maven/org.xerial/sqlite-jdbc/**", "META-INF/services/java.sql.Driver")
    }
    from("LICENSE") { into("META-INF/licenses/WawelAuth") }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val portableServerLibraries = configurations.detachedConfiguration(
    dependencies.create("org.xerial:sqlite-jdbc:$sqliteJdbcVersion"),
    dependencies.create("com.google.guava:guava:17.0"),
    dependencies.create("org.apache.logging.log4j:log4j-api:2.0-beta9"),
    dependencies.create("org.bouncycastle:bcpkix-jdk15to18:$bouncyCastleVersion"),
)
val compilePortableServer = tasks.register<JavaCompile>("compilePortableServer") {
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth"
        include("$root/wawelcore/WawelCore.java")
        include("$root/wawelcore/config/ServerConfig.java", "$root/wawelcore/config/JsonConfigIO.java")
        include("$root/wawelcore/crypto/KeyManager.java", "$root/wawelcore/crypto/PropertySigner.java", "$root/wawelcore/crypto/PropertyVerifier.java")
        include("$root/wawelcore/storage/sqlite/**", "$root/wawelcore/storage/memory/**")
        for (name in listOf("AddressDiagnostics", "OwnerOnlyFileIO")) {
            include("$root/wawelcore/util/$name.java")
        }
        for (name in listOf("FallbackKeyDiscovery", "LegacyRegionNames", "ServerStartup", "TextureFileStore")) {
            include("$root/wawelserver/$name.java")
        }
        include("$root/wawelnet/HttpsCertificate.java")
    })
    classpath = files(
        compilePortableIdentity,
        compilePortableProtocol,
        portableGson,
        portableServerLibraries,
    )
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableServer"))
}

// The local Yggdrasil service must compile without either game adapter.
val hostSources = providers.fileContents(layout.projectDirectory.file("ports/host-sources.txt")).asText
val portableHttp = configurations.detachedConfiguration(
    dependencies.create("io.netty:netty-all:4.0.10.Final"),
    dependencies.create("com.eatthepath:java-otp:0.4.0"),
)
val compilePortableLocalAuth = tasks.register<JavaCompile>("compilePortableLocalAuth") {
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth"
        hostSources.get().lineSequence().filter { it.isNotBlank() }.forEach { include("$root/$it") }
        include("$root/api/SkinImageUtil.java", "$root/wawelcore/image/**")
    })
    classpath = files(compilePortableIdentity, compilePortableProtocol, compilePortableServer,
        portableGson, portableServerLibraries, portableHttp)
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableLocalAuth"))
}

// Use the same client sources as the modern port, without any Minecraft, Forge or UI libraries.
val accountSources = providers.fileContents(layout.projectDirectory.file("ports/account-sources.txt")).asText
val managerSources = providers.fileContents(layout.projectDirectory.file("ports/manager-sources.txt")).asText
val portableQr = configurations.detachedConfiguration(dependencies.create("com.google.zxing:core:3.5.3"))
val compilePortableAccounts = tasks.register<JavaCompile>("compilePortableAccounts") {
    source(mainSourceSet.java.matching {
        val root = "industries/angelic/wawelauth"
        accountSources.get().lineSequence().filter { it.isNotBlank() }.forEach {
            include("$root/wawelclient/$it")
        }
        managerSources.get().lineSequence().filter { it.isNotBlank() }.forEach {
            include("$root/$it")
        }
        include("$root/wawelcore/config/ClientRestrictions.java")
    })
    classpath = files(compilePortableIdentity, compilePortableProtocol, compilePortableForms, compilePortableServer,
        portableGson, portableServerLibraries, portableQr)
    options.annotationProcessorPath = files()
    destinationDirectory.set(layout.buildDirectory.dir("portableAccounts"))
}

tasks.named("check").configure {
    dependsOn(compilePortablePicker, compilePortableForms, compilePortableServer, compilePortableLocalAuth, compilePortableAccounts)
    dependsOn(verifyLegacyBytecode, verifyCurseForgeJars, verifyDistributionJars)
}

fun Any.callNoArg(methodName: String): Any? = javaClass.methods
    .first { it.name == methodName && it.parameterCount == 0 }
    .invoke(this)

@Suppress("UNCHECKED_CAST")
fun configureModrinthSlimJar(extension: Any) {
    (extension.callNoArg("getAdditionalFiles") as ListProperty<Any>).add(reobfJar)
}

plugins.withId("com.modrinth.minotaur") {
    afterEvaluate {
        extensions.findByName("modrinth")?.let(::configureModrinthSlimJar)
    }
    tasks.matching { it.name == "modrinth" }.configureEach {
        dependsOn(fatJar, reobfJar)
    }
}

if (configuredCurseForgeProjectId.isNotEmpty()) {
    plugins.apply(CurseForgeGradlePlugin::class.java)

    val changelogFile = file(System.getenv("CHANGELOG_FILE") ?: "CHANGELOG.md")
    val modVersionProvider = providers.provider {
        val extras = extensions.extraProperties
        if (extras.has("modVersion")) {
            extras.get("modVersion").toString()
        } else {
            projectVersionString()
        }
    }

    val publishCurseforge = tasks.register<TaskPublishCurseForge>("publishCurseforge") {
        group = "publishing"
        description = "Publishes the privacy-restricted WawelAuth jars to CurseForge."
        dependsOn(curseForgeFatJar, reobfCurseForgeJar)

        apiToken = providers.environmentVariable("CURSEFORGE_TOKEN")
        disableVersionDetection()
        val artifact = upload(configuredCurseForgeProjectId, curseForgeFatJar.flatMap { it.archiveFile })
        if (changelogFile.exists()) {
            artifact.changelogType = "markdown"
            artifact.changelog = changelogFile
        }
        artifact.releaseType = modVersionProvider.map { if (it.endsWith("-pre")) "beta" else "release" }
        artifact.addGameVersion(configuredMinecraftVersion, "Forge")
        artifact.addModLoader("Forge")
        artifact.addEnvironment("Client", "Server")

        configuredCurseForgeRelations.split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { relation ->
                val parts = relation.split(":", limit = 2)
                if (parts.size == 2) {
                    artifact.addRelation(parts[1], parts[0])
                }
            }
        if (configuredUsesMixins) {
            artifact.addRelation("unimixins", "requiredDependency")
        }

        val slimArtifact = artifact.withAdditionalFile(reobfCurseForgeJar)
        slimArtifact.displayName = providers.provider {
            "${wawelProp("modName") ?: project.name} ${slimVersion()}"
        }
    }

    if (providers.environmentVariable("CURSEFORGE_TOKEN").orNull != null) {
        tasks.named("publish").configure {
            dependsOn(publishCurseforge)
        }
    }
}

extensions.extraProperties.set("publishableObfJar", fatJar)
extensions.extraProperties.set("publishableDevJar", fatDevJar)
extensions.extraProperties.set("publishableFatJar", fatJar)
afterEvaluate {
    val extras = extensions.extraProperties
    // 67minecraft's extra-file hook; WawelAuth has no separate API jar.
    extras.set("publishableApiJar", reobfJar)
}

tasks.matching { it.name == "publish67Minecraft" }.configureEach {
    dependsOn(fatJar, fatDevJar, reobfJar)
}
