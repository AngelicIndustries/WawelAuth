package industries.angelic.wawelauth.wawelclient;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import industries.angelic.wawelauth.client.picker.ManualServerLogin;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerSignIns;

/** Only a locally supported integration and its fixed hint can be restored from servers.dat. */
public final class ServerLoginNbt {

    private static final String TAG = "wawelServerLogin";

    private static final String PROFILES = "wawelSignIns";

    private ServerLoginNbt() {}

    public static void writeProfiles(NBTTagCompound entry, ServerSignIns settings, String target) {
        NBTTagList list = new NBTTagList();
        settings.forAddress(target)
            .entries()
            .forEach((profile, mode) -> {
                NBTTagCompound row = new NBTTagCompound();
                row.setString("profile", profile);
                row.setString("mode", mode.id);
                row.setString("target", target);
                list.appendTag(row);
            });
        if (list.tagCount() > 0) entry.setTag(PROFILES, list);
        else entry.removeTag(PROFILES);
    }

    public static ServerSignIns readProfiles(NBTTagCompound entry) {
        String target = entry.getString("ip");
        NBTTagList list = entry.getTagList(PROFILES, 10);
        ServerSignIns settings = ServerSignIns.EMPTY;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound row = list.getCompoundTagAt(i);
            String profile = row.getString("profile");
            if (!target.trim()
                .equalsIgnoreCase(
                    row.getString("target")
                        .trim())
                || profile.isEmpty()) continue;
            settings = settings.with(target, profile, ServerSignIns.Mode.parse(row.getString("mode")));
        }
        return settings;
    }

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
        if (!entry.hasKey(TAG, 10)) return null;
        NBTTagCompound login = entry.getCompoundTag(TAG);
        String hint = login.hasKey("hint") ? login.getString("hint") : null;
        ServerLoginBinding binding = ManualServerLogin.PROVIDER
            .restore(login.getString("integration"), login.getString("target"), hint);
        return binding != null && binding.matches(entry.getString("ip")) ? binding : null;
    }
}
