package industries.angelic.wawelauth.mc1201.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// Separate subscriber so the CurseForge build can omit the entire integration.
@Mod.EventBusSubscriber(modid = "wawelauth", value = Dist.CLIENT)
public final class LauncherImportEvents {
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) LauncherImport.tick();
    }
}
