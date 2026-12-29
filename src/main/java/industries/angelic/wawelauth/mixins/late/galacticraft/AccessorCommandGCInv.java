package industries.angelic.wawelauth.mixins.late.galacticraft;

import java.util.Map;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "micdoodle8.mods.galacticraft.core.command.CommandGCInv", remap = false)
public interface AccessorCommandGCInv {

    @Accessor("savedata")
    static Map<String, ItemStack[]> wawelauth$saves() {
        throw new AssertionError();
    }
}
