package com.holywings.iris.conversation;

/**
 * One turn of the running conversation, sent by the client on every request.
 *
 * Iris is stateless and holds no session: the client owns the transcript and replays it each turn
 * (the history-in-request pattern). {@code role} is "guest" or "iris"; the latest turn in a request
 * is always a guest turn (the one Iris must answer now).
 */
public record ChatTurn(String role, String text) {

    public boolean isGuest() {
        return "guest".equalsIgnoreCase(role);
    }

    public boolean isIris() {
        return "iris".equalsIgnoreCase(role);
    }
}
