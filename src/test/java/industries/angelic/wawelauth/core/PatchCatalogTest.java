package industries.angelic.wawelauth.core;

import org.junit.Assert;
import org.junit.Test;

public class PatchCatalogTest {

    @Test
    public void containerRequiresTheReportedVersion() {
        PatchCatalog nei = PatchCatalog.group("NEI_SAVES");
        Assert.assertEquals("container", nei.selector);
        Assert.assertFalse(nei.requiresHash());
        Assert.assertTrue(nei.acceptsVersion("2.9.35-GTNH"));
        Assert.assertFalse(nei.acceptsVersion("2.9.35"));
        Assert.assertFalse(nei.acceptsVersion("2.9.34-GTNH"));
        Assert.assertFalse(nei.acceptsVersion(null));
    }

    @Test
    public void matchingFmlVersionAloneDoesNotIdentifyFtbu() {
        PatchCatalog ftb = PatchCatalog.group("FTB_INVENTORIES");
        Assert.assertEquals("both", ftb.selector);
        Assert.assertTrue(ftb.acceptsVersion("1.0.18.2"));
        Assert.assertTrue(ftb.requiresHash());
        Assert.assertTrue(ftb.acceptsHash("9784de3286db91b654c1f718dad8bf8b3e5f7940cd661aa3af688b6a98e5c5fe"));
        Assert.assertFalse(ftb.acceptsHash(PatchCatalog.digest("crucible")));
    }

    @Test
    public void keepingExtraPatchOnlyAppliesToOldBuild() {
        PatchCatalog base = PatchCatalog.group("TWILIGHT_KEEPING");
        PatchCatalog old = PatchCatalog.group("TWILIGHT_KEEPING_2747");
        Assert.assertTrue(base.acceptsVersion("2.7.47"));
        Assert.assertTrue(old.acceptsVersion("2.7.47"));
        Assert.assertTrue(base.acceptsVersion("2.8.8"));
        Assert.assertFalse(old.acceptsVersion("2.8.8"));
    }

    @Test
    public void distinguishClassicBuildsAndPreserveSpacedFmlVersions() {
        Assert.assertTrue(PatchCatalog.acceptsVersion("HQM_NAMES", "The Journey (4.2.3)"));
        Assert.assertFalse(PatchCatalog.acceptsVersion("HQM_NAMES", "4.2.3"));
        Assert.assertFalse(PatchCatalog.acceptsVersion("HQM_NAMES", "The Journey (4.2.5)"));
        Assert.assertTrue(PatchCatalog.acceptsVersion("HQM_NAMES", "4.4.5-blight"));
        Assert.assertTrue(
            PatchCatalog.group("TWILIGHT_CLASSIC")
                .requiresHash());
        Assert.assertTrue(PatchCatalog.acceptsVersion("TWILIGHT_CLASSIC", "2.3.7"));
        Assert.assertFalse(PatchCatalog.acceptsVersion("TWILIGHT_KEEPING", "2.3.7"));
    }

    @Test(expected = IllegalStateException.class)
    public void reviewTargetsCannotInstallMixins() {
        PatchCatalog.group("SERVER_NAMES");
    }
}
