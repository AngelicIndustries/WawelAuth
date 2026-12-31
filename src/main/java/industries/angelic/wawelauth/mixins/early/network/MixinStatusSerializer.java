package industries.angelic.wawelauth.mixins.early.network;

import java.lang.reflect.Type;

import net.minecraft.network.ServerStatusResponse;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelnet.GameNetwork;

@Mixin(ServerStatusResponse.Serializer.class)
public abstract class MixinStatusSerializer {

    @Inject(method = "serialize", at = @At("RETURN"), require = 1)
    private void wawelauth$write(ServerStatusResponse response, Type type, JsonSerializationContext context,
        CallbackInfoReturnable<JsonElement> cir) {
        JsonElement payload = ((GameNetwork.StatusData) response).wawelauth$getPayload();
        if (payload == null || !(cir.getReturnValue() instanceof JsonObject root)) return;
        JsonObject envelope = new JsonObject();
        envelope.add(WawelAuth.MODID, payload);
        root.add(GameNetwork.ENVELOPE, envelope);
    }

    @Inject(method = "deserialize", at = @At("RETURN"), require = 1)
    private void wawelauth$read(JsonElement json, Type type, JsonDeserializationContext context,
        CallbackInfoReturnable<ServerStatusResponse> cir) {
        if (json instanceof JsonObject root && root.get(GameNetwork.ENVELOPE) instanceof JsonObject envelope) {
            ((GameNetwork.StatusData) cir.getReturnValue()).wawelauth$setPayload(envelope.get(WawelAuth.MODID));
        }
    }
}
