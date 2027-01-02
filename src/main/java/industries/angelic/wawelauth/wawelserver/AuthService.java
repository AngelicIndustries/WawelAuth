package industries.angelic.wawelauth.wawelserver;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import industries.angelic.wawelauth.wawelcore.config.RegistrationPolicy;
import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelcore.crypto.PasswordHasher;
import industries.angelic.wawelauth.wawelcore.data.TextureType;
import industries.angelic.wawelauth.wawelcore.data.TokenState;
import industries.angelic.wawelauth.wawelcore.data.UuidUtil;
import industries.angelic.wawelauth.wawelcore.data.WawelProfile;
import industries.angelic.wawelauth.wawelcore.data.WawelToken;
import industries.angelic.wawelauth.wawelcore.data.WawelUser;
import industries.angelic.wawelauth.wawelcore.storage.InviteDAO;
import industries.angelic.wawelauth.wawelcore.storage.ProfileDAO;
import industries.angelic.wawelauth.wawelcore.storage.TokenDAO;
import industries.angelic.wawelauth.wawelcore.storage.UserDAO;
import industries.angelic.wawelauth.wawelcore.util.StringUtil;
import industries.angelic.wawelauth.wawelnet.NetException;
import industries.angelic.wawelauth.wawelnet.RequestContext;

/**
 * Implements the five /authserver/* Yggdrasil endpoints.
 */
public class AuthService {

    private final UserDAO userDAO;
    private final TokenDAO tokenDAO;
    private final ProfileDAO profileDAO;
    private final InviteDAO inviteDAO;
    private final ProfileService profileService;
    private final RequestRateLimiter rateLimiter;

    private final FactorService factors;
    private final ServerConfig config;

    AuthService(UserDAO userDAO, TokenDAO tokenDAO, ProfileDAO profileDAO, InviteDAO inviteDAO,
        ProfileService profileService, RequestRateLimiter rateLimiter, FactorService factors, ServerConfig config) {
        this.factors = factors;
        this.config = config;
        this.userDAO = userDAO;
        this.tokenDAO = tokenDAO;
        this.profileDAO = profileDAO;
        this.inviteDAO = inviteDAO;
        this.profileService = profileService;
        this.rateLimiter = rateLimiter;
    }

    /**
     * POST /api/wawelauth/register
     * <p>
     * WawelAuth extension endpoint used by the client register dialog.
     * Enforces server registration policy and optional invite consumption.
     */
    public Object register(RequestContext ctx) {
        checkRegistrationIp(ctx);

        String username = StringUtil.trimToNull(ctx.requireJsonString("username"));
        String password = ctx.requireJsonString("password");
        String inviteToken = StringUtil.trimToNull(ctx.optJsonString("inviteToken"));

        if (username == null) {
            throw NetException.illegalArgument("Username is required.");
        }
        checkRegistrationSubject(username);

        if (password == null || password.isEmpty()) {
            throw NetException.illegalArgument("Password is required.");
        }

        if (config.getFeatures()
            .isUsernameCheck()) {
            String usernameRegex = config.getRegistration()
                .getPlayerNameRegex();
            if (!username.matches(usernameRegex)) {
                throw NetException.illegalArgument("Invalid username. Must match: " + usernameRegex);
            }
        }

        RegistrationPolicy policy = config.getRegistration()
            .getPolicy();
        if (policy == RegistrationPolicy.CLOSED) {
            throw NetException.forbidden("Registration is disabled on this server.");
        }
        if (policy == RegistrationPolicy.INVITE_ONLY && inviteToken == null) {
            throw NetException.forbidden("Invite token is required.");
        }

        // Hash first so transaction body does only DB work.
        PasswordHasher.HashResult hashResult = PasswordHasher.hash(password);
        long now = System.currentTimeMillis();

        WawelUser user = new WawelUser();
        user.setUuid(UUID.randomUUID());
        user.setUsername(username);
        user.setPasswordHash(hashResult.getHash());
        user.setPasswordSalt(hashResult.getSalt());
        user.setCreatedAt(now);

        Set<TextureType> uploadable = EnumSet.noneOf(TextureType.class);
        for (String name : config.getRegistration()
            .getDefaultUploadableTextures()) {
            TextureType type = TextureType.fromApiName(name);
            if (type != null) {
                uploadable.add(type);
            }
        }

        WawelProfile profile = new WawelProfile();
        profile.setUuid(UUID.randomUUID());
        profile.setName(username);
        profile.setOwnerUuid(user.getUuid());
        profile.updateOfflineUuid();
        profile.setUploadableTextures(uploadable);
        profile.setCreatedAt(now);

        try {
            factors.transaction(() -> {
                if (userDAO.findByUsername(username) != null) {
                    throw new RegistrationFailedException("Username is already taken.");
                }
                if (profileDAO.findByName(username) != null) {
                    throw new RegistrationFailedException("Profile name is already taken.");
                }

                boolean inviteRequired = policy == RegistrationPolicy.INVITE_ONLY;
                boolean inviteProvided = inviteToken != null;
                if (inviteRequired || inviteProvided) {
                    if (inviteToken == null || !inviteDAO.consume(inviteToken)) {
                        throw new RegistrationFailedException("Invalid or exhausted invite token.");
                    }
                }

                userDAO.create(user);
                profileDAO.create(profile);
                return null;
            });
        } catch (RegistrationFailedException e) {
            throw NetException.forbidden(e.getMessage());
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", UuidUtil.toUnsigned(profile.getUuid()));
        response.put("name", profile.getName());
        return response;
    }

    private WawelUser session(RequestContext ctx) {
        String access = StringUtil.trimToNull(ctx.optJsonString("accessToken"));
        if (access == null) access = StringUtil.trimToNull(ctx.getBearerToken());
        WawelUser user = resolveAuthenticatedUser(access, StringUtil.trimToNull(ctx.optJsonString("clientToken")));
        if (user.isLocked()) throw NetException.forbidden("Account is locked.");
        factors.checkTransport(ctx, user.getUuid());
        return user;
    }

    // Password hashing stays outside the database lock. Recheck the session and password version before commit.
    private WawelUser provePassword(RequestContext ctx) {
        WawelUser user = session(ctx);
        String subject = UuidUtil.toUnsigned(user.getUuid());
        checkPasswordLimits(ctx, subject);
        String password = ctx.requireJsonString("currentPassword");
        if (password.isEmpty() || !PasswordHasher.verify(password, user.getPasswordHash(), user.getPasswordSalt())) {
            recordPasswordFailure(ctx, subject);
            throw NetException.forbidden("Invalid credentials. Invalid username or password.");
        }
        resetPasswordSubject(subject);
        return user;
    }

    private WawelUser recheck(RequestContext ctx, WawelUser verified) {
        WawelUser current = session(ctx);
        if (!current.getUuid()
            .equals(verified.getUuid())
            || !current.getPasswordHash()
                .equals(verified.getPasswordHash()))
            throw NetException.forbidden("Sign in again.");
        return current;
    }

    Object manageFactor(RequestContext ctx) {
        factors.secure(ctx);
        checkTokenIp(ctx);
        String action = ctx.getPathParam("action");
        switch (action) {
            case "complete":
                return factors.complete(ctx, this::issue);
            case "cancel":
                return factors.cancel(ctx);
            case "status":
                return factors.transaction(() -> factors.status(ctx, session(ctx)));
            case "confirm":
                return factors.transaction(() -> factors.confirm(ctx, session(ctx)));
            case "enroll":
            case "replace":
            case "regenerate":
            case "disable":
                WawelUser verified = provePassword(ctx);
                return factors.transaction(() -> {
                    WawelUser user = recheck(ctx, verified);
                    if ("enroll".equals(action) || "replace".equals(action))
                        return factors.setup(ctx, user, "replace".equals(action));
                    if ("regenerate".equals(action)) return factors.regenerate(ctx, user.getUuid());
                    factors.disable(ctx, user.getUuid());
                    return null;
                });
            default:
                throw NetException.notFound("Unknown account action.");
        }
    }

    public Object changePassword(RequestContext ctx) {
        String next = ctx.requireJsonString("newPassword");
        if (next.isEmpty() || next.equals(ctx.requireJsonString("currentPassword")))
            throw NetException.illegalArgument("Choose a different, nonempty password.");
        WawelUser verified = provePassword(ctx);
        PasswordHasher.HashResult hash = PasswordHasher.hash(next);
        return factors.transaction(() -> {
            WawelUser user = recheck(ctx, verified);
            factors.requireProof(ctx, user.getUuid());
            user.setPasswordHash(hash.getHash());
            user.setPasswordSalt(hash.getSalt());
            userDAO.update(user);
            String requesting = StringUtil.trimToNull(ctx.optJsonString("accessToken"));
            if (requesting == null) requesting = StringUtil.trimToNull(ctx.getBearerToken());
            for (WawelToken token : tokenDAO.findByUser(user.getUuid())) {
                if (!token.getAccessToken()
                    .equals(requesting)) tokenDAO.delete(token.getAccessToken());
            }
            return null;
        });
    }

    public Object deleteAccount(RequestContext ctx) {
        WawelUser verified = provePassword(ctx);
        return factors.transaction(() -> {
            UUID user = recheck(ctx, verified).getUuid();
            factors.requireProof(ctx, user);
            factors.revoke(user);
            for (WawelProfile profile : profileDAO.findByOwner(user)) profileDAO.delete(profile.getUuid());
            userDAO.delete(user);
            return null;
        });
    }

    /**
     * POST /authserver/authenticate
     * <p>
     * Authenticates a user and returns access/client tokens plus available profiles.
     */
    public Object authenticate(RequestContext ctx) {
        String username = ctx.requireJsonString("username");
        String password = ctx.requireJsonString("password");
        String clientToken = ctx.optJsonString("clientToken");
        boolean requestUser = ctx.optJsonBoolean("requestUser", false);
        checkPasswordLimits(ctx, username);

        if (clientToken == null) {
            clientToken = UUID.randomUUID()
                .toString()
                .replace("-", "");
        }

        WawelUser user = userDAO.findByUsername(username);
        if (user == null) {
            PasswordHasher.verifyDummy(password, username);
            recordPasswordFailure(ctx, username);
            throw NetException.forbidden("Invalid credentials. Invalid username or password.");
        }

        if (user.isLocked()) {
            PasswordHasher.verifyDummy(password, username);
            recordPasswordFailure(ctx, username);
            throw NetException.forbidden("Account is locked.");
        }

        if (!PasswordHasher.verify(password, user.getPasswordHash(), user.getPasswordSalt())) {
            recordPasswordFailure(ctx, username);
            throw NetException.forbidden("Invalid credentials. Invalid username or password.");
        }
        resetPasswordSubject(username);

        return factors.login(ctx, user, clientToken, requestUser, this::issue);
    }

    private Map<String, Object> issue(WawelUser user, String clientToken, boolean requestUser) {
        // Yggdrasil semantics: authenticating again with the same clientToken for
        // the same user should invalidate previously issued access tokens.
        List<WawelToken> existingTokens = tokenDAO.findByUser(user.getUuid());
        for (WawelToken existing : existingTokens) {
            if (clientToken.equals(existing.getClientToken())) {
                existing.setState(TokenState.INVALID);
                existing.setLastUsedAt(System.currentTimeMillis());
                tokenDAO.update(existing);
            }
        }

        // Create new token
        long now = System.currentTimeMillis();
        WawelToken token = new WawelToken();
        token.setAccessToken(
            UUID.randomUUID()
                .toString()
                .replace("-", ""));
        token.setClientToken(clientToken);
        token.setUserUuid(user.getUuid());
        token.setIssuedAt(now);
        token.setLastUsedAt(now);
        token.setState(TokenState.VALID);

        // Load profiles
        List<WawelProfile> profiles = profileDAO.findByOwner(user.getUuid());

        // Auto-bind if user has exactly one profile
        if (profiles.size() == 1) {
            token.setProfileUuid(
                profiles.get(0)
                    .getUuid());
        }

        // Enforce token cap
        int maxTokens = config.getTokens()
            .getMaxPerUser();
        tokenDAO.evictOldest(user.getUuid(), maxTokens - 1);

        tokenDAO.create(token);

        // Build response
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("accessToken", token.getAccessToken());
        response.put("clientToken", token.getClientToken());

        // Available profiles
        List<Map<String, Object>> availableProfiles = new ArrayList<>();
        for (WawelProfile p : profiles) {
            availableProfiles.add(profileService.buildSimpleProfile(p));
        }
        response.put("availableProfiles", availableProfiles);

        // Selected profile (if auto-bound)
        if (token.hasProfile()) {
            for (WawelProfile p : profiles) {
                if (p.getUuid()
                    .equals(token.getProfileUuid())) {
                    response.put("selectedProfile", profileService.buildSimpleProfile(p));
                    break;
                }
            }
        }

        if (requestUser) {
            response.put("user", buildUserObject(user));
        }

        return response;
    }

    /**
     * POST /authserver/refresh
     * <p>
     * Refreshes an access token. The old token is invalidated and a new one is issued.
     */
    public Object refresh(RequestContext ctx) {
        return factors.transaction(() -> refreshSession(ctx));
    }

    private Object refreshSession(RequestContext ctx) {
        checkTokenIp(ctx);

        String accessToken = ctx.requireJsonString("accessToken");
        String clientToken = ctx.optJsonString("clientToken");
        boolean requestUser = ctx.optJsonBoolean("requestUser", false);

        WawelToken oldToken = tokenDAO.findByTokenPair(accessToken, clientToken);
        if (oldToken == null) {
            throw NetException.forbidden("Invalid token.");
        }

        factors.checkTransport(ctx, oldToken.getUserUuid());
        WawelUser owner = userDAO.findByUuid(oldToken.getUserUuid());
        if (owner == null || owner.isLocked() || !oldToken.isRefreshable()) {
            throw NetException.forbidden("Token has been invalidated.");
        }

        // Resolve profile binding per spec:
        // - If token has no bound profile and selectedProfile is provided, bind it.
        // - If token already has a bound profile, selectedProfile must be omitted or match.
        UUID selectedProfileUuid = null;
        WawelProfile selectedProfile = null;

        UUID requestedProfileUuid = null;
        if (ctx.getJsonBody()
            .has("selectedProfile")
            && !ctx.getJsonBody()
                .get("selectedProfile")
                .isJsonNull()) {
            String profileId = null;
            try {
                profileId = ctx.getJsonBody()
                    .getAsJsonObject("selectedProfile")
                    .get("id")
                    .getAsString();
            } catch (Exception ignored) {}

            if (profileId != null) {
                try {
                    requestedProfileUuid = UuidUtil.fromUnsigned(profileId);
                } catch (IllegalArgumentException e) {
                    throw NetException.illegalArgument("Invalid profile UUID format.");
                }
            }
        }

        if (oldToken.hasProfile()) {
            // Token already bound: selectedProfile must be omitted or match
            if (requestedProfileUuid != null && !requestedProfileUuid.equals(oldToken.getProfileUuid())) {
                throw NetException.illegalArgument(
                    "Token is already bound to a different profile. "
                        + "selectedProfile must be omitted or match the bound profile.");
            }
            selectedProfileUuid = oldToken.getProfileUuid();
            selectedProfile = profileDAO.findByUuid(selectedProfileUuid);
        } else if (requestedProfileUuid != null) {
            // Token not bound: bind to the requested profile
            selectedProfile = profileDAO.findByUuid(requestedProfileUuid);
            if (selectedProfile == null || !selectedProfile.getOwnerUuid()
                .equals(oldToken.getUserUuid())) {
                throw NetException.forbidden("Invalid profile.");
            }
            selectedProfileUuid = requestedProfileUuid;
        }

        // Invalidate old token
        oldToken.setState(TokenState.INVALID);
        tokenDAO.update(oldToken);

        // Enforce token cap (same as authenticate)
        int maxTokens = config.getTokens()
            .getMaxPerUser();
        tokenDAO.evictOldest(oldToken.getUserUuid(), maxTokens - 1);

        // Create new token
        long now = System.currentTimeMillis();
        WawelToken newToken = new WawelToken();
        newToken.setAccessToken(
            UUID.randomUUID()
                .toString()
                .replace("-", ""));
        newToken.setClientToken(oldToken.getClientToken());
        newToken.setUserUuid(oldToken.getUserUuid());
        newToken.setProfileUuid(selectedProfileUuid);
        newToken.setIssuedAt(now);
        newToken.setLastUsedAt(now);
        newToken.setVersion(oldToken.getVersion() + 1);
        newToken.setState(TokenState.VALID);

        tokenDAO.create(newToken);

        // Build response
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("accessToken", newToken.getAccessToken());
        response.put("clientToken", newToken.getClientToken());

        if (selectedProfile != null) {
            response.put("selectedProfile", profileService.buildSimpleProfile(selectedProfile));
        }

        if (requestUser) {
            WawelUser user = userDAO.findByUuid(newToken.getUserUuid());
            if (user != null) {
                response.put("user", buildUserObject(user));
            }
        }

        return response;
    }

    /**
     * POST /authserver/validate
     * <p>
     * Validates an access token. Returns 204 on success.
     */
    public Object validate(RequestContext ctx) {
        checkTokenIp(ctx);

        String accessToken = ctx.requireJsonString("accessToken");
        String clientToken = ctx.optJsonString("clientToken");

        WawelToken token = tokenDAO.findByTokenPair(accessToken, clientToken);
        if (token == null || !token.isUsable()) {
            throw NetException.forbidden("Invalid token.");
        }

        token.setLastUsedAt(System.currentTimeMillis());
        tokenDAO.update(token);

        return null; // 204
    }

    /**
     * POST /authserver/invalidate
     * <p>
     * Invalidates an access token. Always returns 204 (even if token doesn't exist).
     */
    public Object invalidate(RequestContext ctx) {
        checkTokenIp(ctx);

        String accessToken = ctx.requireJsonString("accessToken");
        String clientToken = ctx.optJsonString("clientToken");

        WawelToken token = tokenDAO.findByTokenPair(accessToken, clientToken);
        if (token != null) {
            token.setState(TokenState.INVALID);
            tokenDAO.update(token);
        }

        return null; // 204
    }

    /**
     * POST /authserver/signout
     * <p>
     * Signs out a user by invalidating all their tokens. Returns 204.
     */
    public Object signout(RequestContext ctx) {
        String username = ctx.requireJsonString("username");
        String password = ctx.requireJsonString("password");
        checkPasswordLimits(ctx, username);

        WawelUser user = userDAO.findByUsername(username);
        if (user == null) {
            PasswordHasher.verifyDummy(password, username);
            recordPasswordFailure(ctx, username);
            throw NetException.forbidden("Invalid credentials. Invalid username or password.");
        }

        if (!PasswordHasher.verify(password, user.getPasswordHash(), user.getPasswordSalt())) {
            recordPasswordFailure(ctx, username);
            throw NetException.forbidden("Invalid credentials. Invalid username or password.");
        }
        resetPasswordSubject(username);

        return factors.transaction(() -> {
            WawelUser current = userDAO.findByUuid(user.getUuid());
            if (current == null || !current.getPasswordHash()
                .equals(user.getPasswordHash())) throw NetException.forbidden("Sign in again.");
            factors.requireProof(ctx, user.getUuid());
            factors.revoke(user.getUuid());
            return null;
        });
    }

    private Map<String, Object> buildUserObject(WawelUser user) {
        Map<String, Object> userObj = new LinkedHashMap<>();
        userObj.put("id", UuidUtil.toUnsigned(user.getUuid()));

        List<Map<String, String>> props = new ArrayList<>();
        if (user.getPreferredLanguage() != null && !user.getPreferredLanguage()
            .isEmpty()) {
            Map<String, String> langProp = new LinkedHashMap<>();
            langProp.put("name", "preferredLanguage");
            langProp.put("value", user.getPreferredLanguage());
            props.add(langProp);
        }
        userObj.put("properties", props);

        return userObj;
    }

    private WawelUser resolveAuthenticatedUser(String accessToken, String clientToken) {
        if (accessToken == null) {
            throw NetException.forbidden("Invalid token.");
        }

        WawelToken token = tokenDAO.findByTokenPair(accessToken, clientToken);
        if (token == null || !token.isUsable()) {
            throw NetException.forbidden("Invalid token.");
        }

        WawelUser user = userDAO.findByUuid(token.getUserUuid());
        if (user == null) {
            throw NetException.forbidden("Invalid token.");
        }
        return user;
    }

    private void checkPasswordLimits(RequestContext ctx, String subject) {
        checkPasswordIpLimit(ctx);
        checkPasswordSubjectLimit(subject);
    }

    private void checkPasswordIpLimit(RequestContext ctx) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.checkFailures(
            limits.isEnabled(),
            passwordIpKey(ctx),
            limits.getPasswordIpAttempts(),
            limits.getPasswordWindowSeconds(),
            "Too many authentication attempts.");
    }

    private void checkPasswordSubjectLimit(String subject) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.checkFailures(
            limits.isEnabled(),
            passwordSubjectKey(subject),
            limits.getPasswordSubjectAttempts(),
            limits.getPasswordWindowSeconds(),
            "Too many authentication attempts for this account.");
    }

    private void recordPasswordFailure(RequestContext ctx, String subject) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.recordFailure(limits.isEnabled(), passwordIpKey(ctx), limits.getPasswordWindowSeconds());
        rateLimiter.recordFailure(limits.isEnabled(), passwordSubjectKey(subject), limits.getPasswordWindowSeconds());
    }

    private void resetPasswordSubject(String subject) {
        rateLimiter.reset(passwordSubjectKey(subject));
    }

    private static String passwordIpKey(RequestContext ctx) {
        return "auth:password:ip:" + RequestRateLimiter.keyPart(ctx.getClientIp());
    }

    private static String passwordSubjectKey(String subject) {
        return "auth:password:subject:" + RequestRateLimiter.keyPart(subject);
    }

    private void checkTokenIp(RequestContext ctx) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.check(
            limits.isEnabled(),
            "auth:token:ip:" + RequestRateLimiter.keyPart(ctx.getClientIp()),
            limits.getTokenIpAttempts(),
            limits.getTokenWindowSeconds(),
            "Too many token requests.");
    }

    private void checkRegistrationIp(RequestContext ctx) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.check(
            limits.isEnabled(),
            "auth:register:ip:" + RequestRateLimiter.keyPart(ctx.getClientIp()),
            limits.getRegistrationIpAttempts(),
            limits.getRegistrationWindowSeconds(),
            "Too many registration attempts.");
    }

    private void checkRegistrationSubject(String username) {
        ServerConfig.RateLimits limits = config.getRateLimits();
        rateLimiter.check(
            limits.isEnabled(),
            "auth:register:subject:" + RequestRateLimiter.keyPart(username),
            limits.getRegistrationSubjectAttempts(),
            limits.getRegistrationWindowSeconds(),
            "Too many registration attempts for this username.");
    }

    private static class RegistrationFailedException extends RuntimeException {

        RegistrationFailedException(String message) {
            super(message);
        }
    }
}
