package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.forge1201.client.PluginControls;
import industries.angelic.wawelauth.forge1201.client.ServerBinding;
import industries.angelic.wawelauth.forge1201.client.ServerProxy;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerData.class, remap = false)
abstract class ServerAccount implements ServerBinding.Entry, ServerProxy.Entry, PluginControls.Entry {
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
    }

    @Inject(method = {"write", "m_105378_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$write(CallbackInfoReturnable<CompoundTag> ci) {
        if (wawelauth$proxy != null) wawelauth$proxy.write(ci.getReturnValue(), ((ServerData) (Object) this).ip);
        if (wawelauth$forms != null && wawelauth$forms.matches(((ServerData) (Object) this).ip)) {
            ci.getReturnValue().putString("wawelPluginForms", wawelauth$forms.hint);
            ci.getReturnValue().putString("wawelPluginServer", wawelauth$forms.target);
        }
        var local = wawelauth$local;
        if (local != null) local.write(ci.getReturnValue(), ((ServerData) (Object) this).ip);
        var binding = wawelauth$binding;
        if (binding != null && !((ServerData) (Object) this).isLan()) binding.write(ci.getReturnValue());
    }

    @Inject(method = {"read", "m_105385_"}, at = @At("RETURN"), allow = 1)
    private static void wawelauth$read(CompoundTag tag, CallbackInfoReturnable<ServerData> ci) {
        if (tag.contains("wawelPluginForms")) {
            var mode = ServerLoginBinding.Assistance.fromHint(tag.getString("wawelPluginForms"));
            var forms = mode.bind(tag.getString("wawelPluginServer"));
            if (forms != null && forms.matches(ci.getReturnValue().ip))
                ((PluginControls.Entry) ci.getReturnValue()).wawelauth$forms(forms);
        }
        ((ServerProxy.Entry) ci.getReturnValue()).wawelauth$route(ServerProxy.read(tag));
        var entry = (ServerBinding.Entry) ci.getReturnValue();
        entry.wawelauth$setBinding(ServerBinding.read(tag));
        entry.wawelauth$localProvider(ServerBinding.Local.read(tag, ci.getReturnValue().ip));
    }
}
