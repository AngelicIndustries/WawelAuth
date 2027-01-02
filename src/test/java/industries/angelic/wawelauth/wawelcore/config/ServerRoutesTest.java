package industries.angelic.wawelauth.wawelcore.config;

import org.junit.Assert;
import org.junit.Test;

public class ServerRoutesTest {

    @Test
    public void onlyRelativeAuthRootsCollapseInteriorSlashes() {
        Assert.assertEquals("", ServerConfig.normalizeApiRoutePrefix(null));
        Assert.assertEquals("", ServerConfig.normalizeApiRoutePrefix("https://example.org///"));
        Assert.assertEquals("/wa/auth", ServerConfig.normalizeApiRoutePrefix(" ././wa//auth/// "));
        Assert.assertEquals("/wa//auth", ServerConfig.normalizeApiRoutePrefix("https://example.org/wa//auth/"));
        Assert.assertEquals("http://example.org", ServerConfig.normalizePublicBaseUrl(" example.org/// "));
    }

    @Test
    public void publicInfoMayBeRelativeAbsoluteOrDisabled() {
        Assert.assertEquals("/", ServerConfig.normalizePublicPagePath("///"));
        Assert.assertEquals("/info", ServerConfig.normalizePublicInfoApiPath("./info/", "/"));
        Assert.assertEquals("/wa/info//v1", ServerConfig.normalizePublicInfoApiPath("./info//v1/", " wa/// "));
        Assert.assertEquals("/info", ServerConfig.normalizePublicInfoApiPath("/info/", "/wa"));
        Assert.assertEquals("/", ServerConfig.normalizePublicInfoApiPath("/", "/wa"));
        Assert.assertEquals("", ServerConfig.normalizePublicInfoApiPath("./", "/wa"));
        Assert.assertEquals("", ServerConfig.normalizePublicInfoApiPath(null, "/wa"));
    }
}
