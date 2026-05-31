package com.holywings.iris.web;

import com.holywings.iris.conversation.ChatTurn;
import com.holywings.iris.conversation.IrisHost;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The guest-facing conversation endpoint (Piece 2, multi-turn): the running transcript in, Iris's
 * in-character reply out. Thin by design, all the work lives in {@link IrisHost}.
 *
 * Stateless (history-in-request): the client sends the whole conversation each turn and appends
 * Iris's reply to its own transcript. Graceful: null/empty messages (or a non-guest/blank last
 * turn) yield a warm opener (HTTP 200), and a parser/Claude failure yields an in-character apology
 * with {@code ok:false} (HTTP 200, never a 500). Malformed bodies are handled by
 * {@link WebExceptionHandler} (400).
 */
@RestController
public class ChatController {

    private final IrisHost irisHost;

    public ChatController(IrisHost irisHost) {
        this.irisHost = irisHost;
    }

    /** Request shape: {"messages": [{"role":"guest|iris","text":"..."}, ...]} (latest is a guest turn). */
    public record ChatRequest(List<ChatTurn> messages) {}

    @PostMapping(
            path = "/api/chat",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> chat(@RequestBody ChatRequest request) {
        List<ChatTurn> messages = request == null ? null : request.messages();
        IrisHost.Reply reply = irisHost.reply(messages);

        // Map keys are emitted verbatim (SNAKE_CASE applies to POJO properties, not Map keys).
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reply", reply.text());
        if (!reply.ok()) {
            body.put("ok", false);
        }
        return body;
    }
}
