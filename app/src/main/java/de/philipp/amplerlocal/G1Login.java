package de.philipp.amplerlocal;

/** One connection attempt. Both the Android write and the bike's reply must succeed. */
final class G1Login {
    enum State { SUBSCRIBING, SENT, WAITING, ACCEPTED, DENIED }
    final long expires;
    private State state = State.SUBSCRIBING;
    private Boolean earlyReply;

    G1Login(long expires) { this.expires = expires; }
    State state() { return state; }
    boolean valid(long now) { return now < expires; }
    boolean authorized(long now) { return state == State.ACCEPTED && valid(now); }
    void sent() { if (state == State.SUBSCRIBING) state = State.SENT; }
    void deny() { state = State.DENIED; }
    void written(boolean success) {
        if (!success) { deny(); return; }
        if (state != State.SENT) return;
        state = State.WAITING;
        if (earlyReply != null) reply(earlyReply);
    }
    void reply(boolean accepted) {
        if (state == State.SENT && earlyReply == null) earlyReply = accepted;
        if (state == State.WAITING) state = accepted ? State.ACCEPTED : State.DENIED;
    }
}
