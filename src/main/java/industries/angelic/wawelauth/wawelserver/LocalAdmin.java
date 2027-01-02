package industries.angelic.wawelauth.wawelserver;

import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import industries.angelic.wawelauth.wawelcore.WawelCore;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.PasswordHasher;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.data.WawelInvite;
import industries.angelic.wawelauth.wawelcore.data.WawelProfile;
import industries.angelic.wawelauth.wawelcore.data.WawelUser;
import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelnet.HttpsContextProvider;
import industries.angelic.wawelauth.wawelnet.NetException;

/** Operations for one running host. The game adapter enforces operator access before dispatch. */
public final class LocalAdmin {

    public interface Reply {

        void success(String text);

        void error(String text);

        void copyInvite(String code);
    }

    private final LocalAuthService local;
    private final FactorService.Reset consoleReset = new FactorService.Reset(false);
    private AdminHost host;
    private final SqliteDatabase database;
    private final ServerConfig config;
    private final AtomicBoolean rotatingFactorKey = new AtomicBoolean();
    private static final String INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final SecureRandom INVITE_RANDOM = new SecureRandom();

    LocalAdmin(LocalAuthService local, SqliteDatabase database, ServerConfig config) {
        this.local = local;
        this.database = database;
        this.config = config;
    }

    void attach(AdminHost host) {
        this.host = host;
    }

    Set<UUID> enrolledUsers() {
        return local.factorStore.enrolledUsers();
    }

    boolean panelResetAllowed() {
        return local.factors.canReset(true);
    }

    String resetFactor(FactorService.Reset request, UUID subject, String confirmation) {
        String prompt = local.factors.reset(request, subject, confirmation);
        if (prompt != null) return prompt;
        WawelCore.LOG.warn(
            "Reset 2FA and revoked sessions for local account {} via {}",
            subject,
            request.panel ? "admin panel" : "dedicated console");
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        for (WawelProfile profile : local.profileDAO.findByOwner(subject)) ids.add(profile.getUuid());
        if (!ids.isEmpty() && host != null) {
            Runnable disconnect = () -> host
                .kick(ids, new LinkedHashSet<>(), "Your two-step verification was reset. Sign in and set it up again.");
            if (host.onServerThread()) disconnect.run();
            else host.schedule(disconnect);
        }
        return null;
    }

    private void resetFactor(Reply reply, String[] args) {
        WawelUser user = local.userDAO.findByUsername(args[2]);
        if (user == null) {
            reply.error("Local account not found.");
            return;
        }
        try {
            String prompt = resetFactor(consoleReset, user.getUuid(), args.length == 4 ? args[3] : null);
            if (prompt == null) reply.success("Reset 2FA for " + user.getUsername() + ". Ask them to set it up again.");
            else reply.success(
                "Verify ownership independently. This removes 2FA and signs out all sessions. "
                    + "Confirm within 60 seconds with wawelauth factors reset "
                    + user.getUsername()
                    + " "
                    + prompt);
        } catch (NetException ex) {
            reply.error(ex.getErrorMessage());
        }
    }

    public List<WawelInvite> invites() {
        return local.inviteDAO.listAll();
    }

    public void execute(Reply reply, String senderName, boolean console, Executor workers, String... args) {
        if (args.length == 0) {
            reply.error("Missing command.");
        } else if ("register".equalsIgnoreCase(args[0])) {
            register(reply, args);
        } else if ("invite".equalsIgnoreCase(args[0])) {
            invite(reply, senderName, args);
        } else if (!console) {
            reply.error("Run this command from the dedicated server console.");
        } else if ("https".equalsIgnoreCase(args[0])) {
            if (args.length == 2 && "reload".equalsIgnoreCase(args[1])) {
                try {
                    reply.success(
                        "Reloaded external HTTPS certificate SHA-256 " + HttpsContextProvider.reloadExternal());
                } catch (Exception failure) {
                    WawelCore.LOG.warn("External HTTPS certificate reload failed", failure);
                    reply.error("Certificate reload failed. Check the server log.");
                }
            } else reply.error("Usage: /wawelauth https reload");
        } else if ("factors".equalsIgnoreCase(args[0])) {
            if (args.length == 2 && "rotate".equalsIgnoreCase(args[1])) {
                rotateFactorKey(workers);
                reply.success("Factor key rotation started. Check the server log for completion.");
            } else if (args.length == 2 && "status".equalsIgnoreCase(args[1])) {
                reply.success("Factor key path: " + factorKeyName());
            } else if ((args.length == 3 || args.length == 4) && "reset".equalsIgnoreCase(args[1])) {
                resetFactor(reply, args);
            } else reply.error("Usage: /wawelauth factors <status|rotate|reset <username> [confirmation]>");
        } else reply.error("Unknown command.");
    }

    private String factorKeyName() {
        return local.factorStore.activeKey()
            .getFileName()
            .toString();
    }

    private void rotateFactorKey(Executor workers) {
        if (!rotatingFactorKey.compareAndSet(false, true))
            throw new IllegalStateException("Rotation already in progress");
        try {
            workers.execute(() -> {
                try {
                    local.factorStore.rotateKey();
                    WawelCore.LOG.info(
                        "Rotated factor key to {}. Back up the new key and database. Previous key retained.",
                        factorKeyName());
                } catch (RuntimeException e) {
                    WawelCore.LOG.error("Factor key rotation failed. Check the active key and database.", e);
                } finally {
                    rotatingFactorKey.set(false);
                }
            });
        } catch (RuntimeException e) {
            rotatingFactorKey.set(false);
            throw e;
        }
    }

    private void register(Reply reply, String[] args) {
        if (args.length != 3) {
            reply.error("Usage: /wawelauth register <username> <password>");
            return;
        }

        String username = args[1];
        String password = args[2];

        if (config.getFeatures()
            .isUsernameCheck()) {
            // Validate username against config regex
            String regex = config.getRegistration()
                .getPlayerNameRegex();
            if (!username.matches(regex)) {
                reply.error("Invalid username. Must match: " + regex);
                return;
            }
        }

        // Check if username is taken
        if (local.userDAO.findByUsername(username) != null) {
            reply.error("Username '" + username + "' is already taken.");
            return;
        }

        // Check if profile name is taken
        if (local.profileDAO.findByName(username) != null) {
            reply.error("A profile with name '" + username + "' already exists.");
            return;
        }

        // Hash password
        PasswordHasher.HashResult hashResult = PasswordHasher.hash(password);

        // Create user
        long now = System.currentTimeMillis();
        WawelUser user = new WawelUser();
        user.setUuid(UUID.randomUUID());
        user.setUsername(username);
        user.setPasswordHash(hashResult.getHash());
        user.setPasswordSalt(hashResult.getSalt());
        user.setCreatedAt(now);

        // Create profile with uploadable textures from config
        Set<TextureType> uploadable = EnumSet.noneOf(TextureType.class);
        for (String name : config.getRegistration()
            .getDefaultUploadableTextures()) {
            TextureType type = TextureType.fromApiName(name);
            if (type != null) uploadable.add(type);
        }

        WawelProfile profile = new WawelProfile();
        profile.setUuid(UUID.randomUUID());
        profile.setName(username);
        profile.setOwnerUuid(user.getUuid());
        profile.updateOfflineUuid();
        profile.setUploadableTextures(uploadable);
        profile.setCreatedAt(now);

        // Insert both in a single transaction: rolls back on any failure
        database.runInTransaction(() -> {
            local.userDAO.create(user);
            local.profileDAO.create(profile);
        });

        reply.success("Registered user '" + username + "'");
        reply.success("Profile UUID: " + UuidUtil.toUnsigned(profile.getUuid()));
    }

    private void invite(Reply reply, String senderName, String[] args) {
        if (args.length < 2) {
            reply.error("Usage: /wawelauth invite <create|list|delete|purge> ...");
            return;
        }

        String mode = args[1].toLowerCase(java.util.Locale.ROOT);
        if ("create".equals(mode)) {
            int uses = config.getInvites()
                .getDefaultUses();
            if (args.length >= 3) {
                try {
                    uses = parseInviteUses(args[2]);
                } catch (NumberFormatException e) {
                    reply.error("Invalid uses value: " + args[2]);
                    return;
                }
            }
            if (uses == 0 || uses < -1) {
                reply.error("Invite uses must be -1 (unlimited) or a positive number.");
                return;
            }

            UUID createdBy = null;
            WawelUser creator = local.userDAO.findByUsername(senderName);
            if (creator != null) {
                createdBy = creator.getUuid();
            }

            String code = createUniqueInviteCode();
            WawelInvite invite = new WawelInvite();
            invite.setCode(code);
            invite.setCreatedAt(System.currentTimeMillis());
            invite.setCreatedBy(createdBy);
            invite.setUsesRemaining(uses);
            local.inviteDAO.create(invite);

            reply.success("Created invite: " + code + " (uses: " + formatInviteUses(uses) + ")");
            reply.copyInvite(code);
            return;
        }

        if ("list".equals(mode)) {
            List<WawelInvite> invites = local.inviteDAO.listAll();
            if (invites.isEmpty()) {
                reply.success("No invites.");
                return;
            }
            reply.success("Invites (" + invites.size() + "):");
            for (WawelInvite invite : invites) {
                reply.success(
                    " - " + invite.getCode()
                        + " | uses: "
                        + formatInviteUses(invite.getUsesRemaining())
                        + " | createdAt: "
                        + invite.getCreatedAt());
            }
            return;
        }

        if ("delete".equals(mode)) {
            if (args.length < 3) {
                reply.error("Usage: /wawelauth invite delete <code>");
                return;
            }
            String code = args[2];
            if (local.inviteDAO.findByCode(code) == null) {
                reply.error("Invite not found: " + code);
                return;
            }
            local.inviteDAO.delete(code);
            reply.success("Deleted invite: " + code);
            return;
        }

        if ("purge".equals(mode)) {
            local.inviteDAO.purgeConsumed();
            reply.success("Purged fully consumed invites.");
            return;
        }

        reply.error("Unknown invite subcommand: " + args[1]);
        reply.error("Usage: /wawelauth invite <create|list|delete|purge> ...");
    }

    private String createUniqueInviteCode() {
        for (int attempt = 0; attempt < 16; attempt++) {
            String code = randomInviteCode(4, 5);
            if (local.inviteDAO.findByCode(code) == null) {
                return code;
            }
        }
        throw new RuntimeException("Failed to generate a unique invite code.");
    }

    private static String randomInviteCode(int groups, int charsPerGroup) {
        StringBuilder out = new StringBuilder(groups * charsPerGroup + (groups - 1));
        for (int g = 0; g < groups; g++) {
            if (g > 0) {
                out.append('-');
            }
            for (int i = 0; i < charsPerGroup; i++) {
                int idx = INVITE_RANDOM.nextInt(INVITE_ALPHABET.length());
                out.append(INVITE_ALPHABET.charAt(idx));
            }
        }
        return out.toString();
    }

    private static int parseInviteUses(String raw) {
        if ("unlimited".equalsIgnoreCase(raw)) {
            return -1;
        }
        return Integer.parseInt(raw);
    }

    private static String formatInviteUses(int uses) {
        return uses == -1 ? "unlimited" : String.valueOf(uses);
    }

}
