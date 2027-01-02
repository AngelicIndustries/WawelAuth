package industries.angelic.wawelauth.wawelserver;

import java.util.Collection;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import industries.angelic.wawelauth.wawelcore.admission.AdmissionClient;

/** Consume the private transfer property before publishing a forwarded Authlib profile. */
public final class ForwardedProfile {

    private ForwardedProfile() {}

    public static UUID takeAttempt(GameProfile profile) {
        Collection<Property> properties = profile.getProperties()
            .removeAll(AdmissionClient.PROPERTY);
        if (properties.size() != 1 || profile.getId() == null || profile.getName() == null) return null;
        String value = properties.iterator()
            .next()
            .getValue();
        if (value == null) return null;
        try {
            UUID attempt = UUID.fromString(value);
            return attempt.toString()
                .equals(value) ? attempt : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
