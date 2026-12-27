package industries.angelic.wawelauth.client.picker;

import java.util.Iterator;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Read-only server choice. Callers verify that a saved binding still exists before passing it in. */
public final class AccountChoice {

    public enum Source {
        BOUND,
        DEFAULT,
        ONLY_MATCH,
        ASK,
        NONE
    }

    public final Source source;
    public final long accountId;

    private AccountChoice(Source source, long accountId) {
        this.source = source;
        this.accountId = accountId;
    }

    /** A local account with an available provider, accepted by the server if it advertised any requirements. */
    public static final class Candidate {

        public final long id;
        public final boolean expired;

        public Candidate(long id, boolean expired) {
            this.id = id;
            this.expired = expired;
        }
    }

    /** Keep the common default and unknown-ping paths free of account list reads. */
    public static AccountChoice resolve(long boundId, boolean known, Candidate preferred,
        Supplier<Stream<Candidate>> accepted) {
        if (boundId >= 0) return new AccountChoice(Source.BOUND, boundId);
        if (preferred != null && !preferred.expired) return new AccountChoice(Source.DEFAULT, preferred.id);
        if (!known) return new AccountChoice(Source.NONE, -1L);

        boolean any = false;
        long only = -1L;
        Iterator<Candidate> matches = accepted.get()
            .iterator();
        while (matches.hasNext()) {
            Candidate candidate = matches.next();
            any = true;
            // Expired accounts can be chosen manually, but must never win an automatic pick.
            if (candidate.expired) continue;
            if (only >= 0) return new AccountChoice(Source.ASK, -1L);
            only = candidate.id;
        }
        if (only >= 0) return new AccountChoice(Source.ONLY_MATCH, only);
        return new AccountChoice(any ? Source.ASK : Source.NONE, -1L);
    }
}
