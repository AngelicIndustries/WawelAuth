package industries.angelic.wawelauth.client.gui;

import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

public class AccountToastTest {

    @Test
    public void slidesPausesForHoverAndConsumesOnlyOneClick() {
        ClientProvider provider = new ClientProvider();
        AccountToast.show(() -> "One", () -> "Text", new UUID(0, 1), "One", provider, 1);
        AccountToast.show(() -> "Two", () -> "Text", new UUID(0, 2), "Two", provider, 2);
        AccountToast toast = AccountToast.frame(0, 480, -1, -1, String::length);
        Assert.assertNull(AccountToast.click(479, 0));
        Assert.assertSame(toast, AccountToast.frame(300, 480, -1, -1, String::length));
        Assert.assertNull(AccountToast.click(319, 0));
        Assert.assertSame(toast, AccountToast.frame(5300, 480, 479, 0, String::length));
        Assert.assertSame(toast, AccountToast.frame(6300, 480, -1, -1, String::length));
        Assert.assertSame(toast, AccountToast.click(320, 31));
        Assert.assertNull(AccountToast.click(320, 31));
        AccountToast second = AccountToast.frame(6301, 480, -1, -1, String::length);
        Assert.assertEquals(2, second.accountId);
        AccountToast.frame(6601, 480, -1, -1, String::length);
        Assert.assertNull(AccountToast.frame(12000, 480, -1, -1, String::length));
        Assert.assertNull(AccountToast.click(479, 0));
    }
}
