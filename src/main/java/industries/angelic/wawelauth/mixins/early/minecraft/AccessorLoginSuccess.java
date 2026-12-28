package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.network.login.server.S02PacketLoginSuccess;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import com.mojang.authlib.GameProfile;

@Mixin(S02PacketLoginSuccess.class)
public interface AccessorLoginSuccess {

    @Accessor("field_149602_a")
    GameProfile wawelauth$profile();
}
