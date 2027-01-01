package industries.angelic.wawelauth.client.auth;

/** One settings opening. A failed rename leaves the last saved name available to Reset. */
public final class ProviderEditor {

    public interface Service {

        void check(String name);

        void rename(String previous, String next);

        void remove(String name);
    }

    private final Service service;
    public final boolean editable;
    private String name;

    public ProviderEditor(String name, boolean editable, Service service) {
        this.name = name;
        this.editable = editable;
        this.service = service;
    }

    public String name() {
        return name;
    }

    public boolean dirty(String draft) {
        return editable && !name.equals(draft.trim());
    }

    /** Return a translation key for local validation errors. Storage errors propagate to the view. */
    public String apply(String draft) {
        if (!editable) return "wawelauth.gui.account_manager.provider_managed_rename_forbidden";
        String next = draft.trim();
        if (next.isEmpty()) return "wawelauth.gui.account_manager.provider_name_empty";
        if (dirty(next)) {
            service.rename(name, next);
            name = next;
        }
        return null;
    }

    public void checkCurrent() {
        service.check(name);
    }

    public void remove() {
        if (!editable) throw new IllegalStateException("Cannot remove a managed provider");
        service.remove(name);
    }
}
