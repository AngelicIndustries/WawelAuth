package industries.angelic.wawelauth.wawelclient;

import net.minecraft.nbt.NBTTagCompound;

import industries.angelic.wawelauth.client.picker.ManualServerLogin;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

/** Only a locally supported integration and its fixed hint can be restored from servers.dat. */
public final class ServerLoginNbt {

    private static final String TAG = "wawelServerLogin";

    private ServerLoginNbt() {}

    public static void write(NBTTagCompound entry, ServerLoginBinding binding) {
        if (binding == null || !binding.matches(entry.getString("ip"))) {
            entry.removeTag(TAG);
            return;
        }
        NBTTagCompound login = new NBTTagCompound();
        login.setString("integration", binding.integration);
        login.setString("target", binding.target);
        if (binding.hint != null) login.setString("hint", binding.hint);
        entry.setTag(TAG, login);
    }

    public static ServerLoginBinding read(NBTTagCompound entry) {
        String address = entry.getString("ip");
        if (!entry.hasKey(TAG, 10)) return null;
        NBTTagCompound login = entry.getCompoundTag(TAG);
        String hint = login.hasKey("hint") ? login.getString("hint") : null;
        if ("assistance".equals(login.getString("integration"))) {
            if (!address.trim()
                .equalsIgnoreCase(
                    login.getString("target")
                        .trim()))
                return null;
            return Assistance.AUTHME.id.equals(hint) ? Assistance.AUTHME.bind(address) : Assistance.OFF.bind(address);
        }
        ServerLoginBinding binding = ManualServerLogin.PROVIDER
            .restore(login.getString("integration"), login.getString("target"), hint);
        return binding != null && binding.matches(address) ? binding : null;
    }
}
