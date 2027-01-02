package industries.angelic.wawelauth.mc1201.mixin;

import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.mc1201.client.ServerBinding;
import industries.angelic.wawelauth.mc1201.client.ServerProxy;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerData.class)
public abstract class ServerAccount implements ServerBinding.Entry {
    @Unique private ServerLoginBinding wawelauth$forms;

    public ServerLoginBinding wawelauth$forms() { return wawelauth$forms; }
    public void wawelauth$forms(ServerLoginBinding forms) { wawelauth$forms = forms; }

    @Unique private volatile ServerProxy wawelauth$proxy;

    public ServerProxy wawelauth$route() { return wawelauth$proxy; }
    public void wawelauth$route(ServerProxy route) { wawelauth$proxy = route; }

    @Unique private volatile ServerBinding.Local wawelauth$local;
    public ServerBinding.Local wawelauth$localProvider() { return wawelauth$local; }
    public void wawelauth$localProvider(ServerBinding.Local provider) { wawelauth$local = provider; }

    @Unique private volatile ServerBinding wawelauth$binding;

    public ServerBinding wawelauth$getBinding() {
        return wawelauth$binding;
    }

    public void wawelauth$setBinding(ServerBinding binding) {
        wawelauth$binding = binding;
        if (binding != null && binding.id() >= 0) ServerBinding.track(this);
    }

    @Inject(method = {"write", "m_105378_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$write(CallbackInfoReturnable<CompoundTag> ci) {
        var server = (ServerData) (Object) this;
        ServerBinding.discardRetargeted(this, server.ip);
        if (wawelauth$proxy != null) wawelauth$proxy.write(ci.getReturnValue(), server.ip);
        if (wawelauth$forms != null) {
            ci.getReturnValue().putString("wawelPluginForms", wawelauth$forms.hint);
            ci.getReturnValue().putString("wawelPluginServer", wawelauth$forms.target);
        }
        var local = wawelauth$local;
        if (local != null) local.write(ci.getReturnValue(), server.ip);
        var binding = wawelauth$binding;
        if (binding != null && !server.isLan()) binding.write(ci.getReturnValue());
    }

    @Inject(method = {"read", "m_105385_"}, at = @At("RETURN"), allow = 1)
    private static void wawelauth$read(CompoundTag tag, CallbackInfoReturnable<ServerData> ci) {
        var entry = (ServerBinding.Entry) ci.getReturnValue();
        if (tag.contains("wawelPluginForms")) {
            var mode = ServerLoginBinding.Assistance.fromHint(tag.getString("wawelPluginForms"));
            entry.wawelauth$forms(mode.bind(tag.getString("wawelPluginServer")));
        }
        entry.wawelauth$route(ServerProxy.read(tag));
        entry.wawelauth$setBinding(ServerBinding.read(tag));
        entry.wawelauth$localProvider(ServerBinding.Local.read(tag, ci.getReturnValue().ip));
        ServerBinding.discardRetargeted(entry, ci.getReturnValue().ip);
    }
}
