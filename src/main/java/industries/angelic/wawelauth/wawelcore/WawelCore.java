package industries.angelic.wawelauth.wawelcore;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Shared application metadata and logging without loading the Forge entry point. */
public final class WawelCore {

    public static final String ID = "wawelauth";
    public static final String NAME = "Wawel Auth";
    public static final Logger LOG = LogManager.getLogger(ID);

    private WawelCore() {}
}
