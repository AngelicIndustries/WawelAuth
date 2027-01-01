package industries.angelic.wawelauth.wawelclient.lan;

import java.lang.reflect.Field;

/** Shared optional e4mc lifecycle. Calling the whole network listener's stop would disconnect the host too. */
public final class E4mcSession {

    private E4mcSession() {}

    private static Field sessionField() throws ReflectiveOperationException {
        try {
            return Class.forName("link.e4mc.E4mcClient")
                .getField("session");
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }

    public static Object active() throws ReflectiveOperationException {
        Field field = sessionField();
        Object session = field == null ? null : field.get(null);
        return session != null && "STARTED".equals(state(session)) ? session : null;
    }

    private static String state(Object session) throws ReflectiveOperationException {
        return String.valueOf(
            session.getClass()
                .getField("state")
                .get(session));
    }

    public static void stop() throws ReflectiveOperationException {
        Field field = sessionField();
        Object session = field == null ? null : field.get(null);
        if (session == null) return;
        String state = state(session);
        if (!"STOPPED".equals(state) && !"STOPPING".equals(state)) {
            session.getClass()
                .getMethod("stop")
                .invoke(session);
        }
        // A stopped session can otherwise be restarted with /e4mc while the world is private.
        if (field.get(null) == session) field.set(null, null);
    }
}
