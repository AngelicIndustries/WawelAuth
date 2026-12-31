package industries.angelic.wawelauth.client;

import net.minecraft.client.Minecraft;

import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.sdl.SDL_EventFilterI;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import industries.angelic.wawelauth.WawelAuth;
import me.eigenraven.lwjgl3ify.api.Lwjgl3Aware;

/** SDL3 boundary adapted from AngelLib WindowDropTarget (2157406, LGPL-3.0). */
@Lwjgl3Aware
public final class SdlDropEvents {

    private static final SdlDropEvents INSTANCE = new SdlDropEvents();
    // SDL holds a native pointer for the rest of the process. Keep its Java callback alive too.
    private final SDL_EventFilterI watch = this::event;
    private String file, text;

    private SdlDropEvents() {}

    static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(INSTANCE);
    }

    @SubscribeEvent
    public void install(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.START) return;
        FMLCommonHandler.instance()
            .bus()
            .unregister(this);
        try {
            if (!SDLEvents.SDL_AddEventWatch(watch, 0L)) WawelAuth.LOG.warn("SDL declined the file drop listener");
        } catch (LinkageError | RuntimeException e) {
            WawelAuth.LOG.warn("Could not install the SDL drop listener", e);
        }
    }

    private boolean event(long userdata, long address) {
        try {
            SDL_Event event = SDL_Event.create(address);
            switch (event.type()) {
                case SDLEvents.SDL_EVENT_DROP_BEGIN -> {
                    file = text = null;
                    schedule(WindowDropHandler::begin);
                }
                case SDLEvents.SDL_EVENT_DROP_POSITION -> schedule(WindowDropHandler::pulse);
                case SDLEvents.SDL_EVENT_DROP_FILE -> file = event.drop()
                    .dataString();
                case SDLEvents.SDL_EVENT_DROP_TEXT -> {
                    text = event.drop()
                        .dataString();
                    schedule(WindowDropHandler::begin);
                }
                case SDLEvents.SDL_EVENT_DROP_COMPLETE -> {
                    // Copy the strings before SDL releases the event or another drag begins.
                    String droppedText = text, droppedFile = file;
                    file = text = null;
                    schedule(() -> WindowDropHandler.complete(droppedText, droppedFile));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            WawelAuth.LOG.warn("Could not process the SDL drop", e);
        }
        return true;
    }

    private static void schedule(Runnable task) {
        Minecraft.getMinecraft()
            .func_152344_a(task);
    }
}
