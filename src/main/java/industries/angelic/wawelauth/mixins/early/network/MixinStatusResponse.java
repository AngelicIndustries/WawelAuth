package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.network.ServerStatusResponse;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.google.gson.JsonElement;

import industries.angelic.wawelauth.wawelnet.GameNetwork;

@Mixin(ServerStatusResponse.class)
public abstract class MixinStatusResponse implements GameNetwork.StatusData {

    @Unique
    private JsonElement wawelauth$payload;

    @Override
    public JsonElement wawelauth$getPayload() {
        return wawelauth$payload;
    }

    @Override
    public void wawelauth$setPayload(JsonElement payload) {
        wawelauth$payload = payload;
    }
}
