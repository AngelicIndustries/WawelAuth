package industries.angelic.wawelauth.compat;

import java.lang.reflect.Method;

import cpw.mods.fml.common.Loader;

/** One axis per list. Link only the optional public Scrolling Extras API. */
public final class ScrollAxis {

    private Object axis;
    private Method enabled, wheel, position, active, stop;
    private boolean initialized, moving;

    public boolean wheel(float current, float step, float max) {
        if (step == 0 || max <= 0) return false;
        try {
            if (!initialized) {
                initialized = true;
                Class<?> api = Class.forName(
                    "industries.angelic.scrollingextras.api.ScrollingExtrasApi",
                    false,
                    ScrollAxis.class.getClassLoader());
                if (!Loader.isModLoaded("scrollingextras")) return false;
                Method create = api.getMethod("create");
                Class<?> type = create.getReturnType();
                enabled = api.getMethod("isEnabled");
                wheel = type.getMethod("wheel", float.class, float.class, float.class, float.class);
                position = type.getMethod("position");
                active = type.getMethod("isActive");
                stop = type.getMethod("stop");
                axis = create.invoke(null);
            }
            if (axis == null) return false;
            if (!(boolean) enabled.invoke(null)) {
                stop();
                return false;
            }
            wheel.invoke(axis, current, step, 0f, max);
            moving = true;
            return true;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            axis = null;
            moving = false;
            return false;
        }
    }

    public float position(float current, float max) {
        if (!moving) return current;
        try {
            float next = (float) position.invoke(axis);
            moving = (boolean) active.invoke(axis);
            if (next > max || max <= 0) stop();
            return Math.max(0, Math.min(next, max));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            axis = null;
            moving = false;
            return current;
        }
    }

    public void stop() {
        if (!moving) return;
        moving = false;
        try {
            stop.invoke(axis);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            axis = null;
        }
    }
}
