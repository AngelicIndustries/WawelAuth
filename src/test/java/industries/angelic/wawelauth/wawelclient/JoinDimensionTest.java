package industries.angelic.wawelauth.wawelclient;

import org.junit.Assert;
import org.junit.Test;

public class JoinDimensionTest {

    @Test
    public void restoresSignedByteTruncationOnJoin() {
        for (int dimension : new int[] { -901, -129, -128, -1, 0, 1, 127, 128, 256, 901, 902 }) {
            Assert.assertEquals(dimension, JoinDimension.resolve((byte) dimension, dimension));
        }
    }

    @Test
    public void preservesExistingCorrectionsAndUnrelatedOverrides() {
        Assert.assertEquals(901, JoinDimension.resolve(901, 901));
        Assert.assertEquals(901, JoinDimension.resolve(901, 1157));
        Assert.assertEquals(-1, JoinDimension.resolve(-1, 901));
    }
}
