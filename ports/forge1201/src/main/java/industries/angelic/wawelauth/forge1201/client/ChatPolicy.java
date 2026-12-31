package industries.angelic.wawelauth.forge1201.client;

import com.google.gson.JsonObject;

/** Advisory fields from the status ping. Neither is evidence of a particular installed mod or chat key. */
record ChatPolicy(boolean enforcesSecureChat, boolean preventsChatReports) {
    static final ChatPolicy UNKNOWN = new ChatPolicy(false, false);

    enum Notice { NONE, MISSING_KEY, REPORTS_OFF, BOTH }

    Notice notice(boolean lacksChatKey) {
        if (lacksChatKey && enforcesSecureChat) return preventsChatReports ? Notice.BOTH : Notice.MISSING_KEY;
        return preventsChatReports ? Notice.REPORTS_OFF : Notice.NONE;
    }

    static ChatPolicy fromStatus(JsonObject status) {
        return new ChatPolicy(advertised(status, "enforcesSecureChat"), advertised(status, "preventsChatReports"));
    }

    private static boolean advertised(JsonObject status, String field) {
        var value = status.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }
}
