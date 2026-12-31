package industries.angelic.wawelauth.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.launchwrapper.Launch;

import com.falsepattern.deploader.DeploaderStub;
import com.gtnewhorizon.gtnhmixins.IEarlyMixinLoader;
import com.gtnewhorizon.gtnhmixins.builders.IMixins;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import industries.angelic.wawelauth.WawelAuth;

@SuppressWarnings("unused")
@IFMLLoadingPlugin.MCVersion("1.7.10")
public class EarlyMixinLoader implements IEarlyMixinLoader, IFMLLoadingPlugin {

    static {
        DeploaderStub.bootstrap(false);
        DeploaderStub.runDepLoader();
        Deps.load();
    }

    // Keep programmatic loader references behind a class loaded only after the stub bootstrap.
    private static class Deps {

        static void load() {
            SqliteDependencies.load();
        }
    }

    @Override
    public String getMixinConfig() {
        return "mixins." + WawelAuth.MODID + ".early.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedCoreMods) {
        List<String> base = ServerPatches.select(IMixins.getEarlyMixins(Mixins.class, loadedCoreMods));
        boolean angelLib = Launch.classLoader.getResource("industries/angelic/angellib/core/EarlyMixinLoader.class")
            != null;
        return NetworkMixins.select(
            base,
            angelLib,
            FMLLaunchHandler.side()
                .isClient());
    }

    @Override
    public String[] getASMTransformerClass() {
        return null;
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {}

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
