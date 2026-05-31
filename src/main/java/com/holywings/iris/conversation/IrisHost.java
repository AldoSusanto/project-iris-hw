package com.holywings.iris.conversation;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.filter.ScoredVenue;
import com.holywings.iris.filter.VenueMatcher;
import com.holywings.iris.loader.VenueDataLoader;
import com.holywings.iris.model.Venue;
import com.holywings.iris.parser.GuestIntentParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Iris's multi-turn conversational layer (Piece 3): the running transcript in, one in-character
 * reply out. Stateless (history-in-request): it re-parses the accumulated guest text and re-matches
 * venues every turn, then hands the ranked venues' FULL prose plus their menus and the transcript
 * to Claude through the verbatim system-prompt template.
 *
 * Piece 3 adds two dynamic-context features (neither touches the persona .txt): a booking SIGNAL
 * (the model emits a hidden [[BOOKING_CONFIRMED]] marker, which we strip and turn into a
 * {@link BookingNotifier} ops brief) and a "who built me" easter egg (an Aldo block injected only
 * when an authorship question is detected in the latest guest message).
 *
 * Uses the same Sonnet model the parser uses (kept consistent on purpose) but a higher temperature:
 * the parser does deterministic extraction (0.0), whereas Iris's reply is creative writing, so her
 * voice gets room to breathe at {@value #TEMPERATURE}. The global Haiku default is untouched.
 *
 * Graceful by design: blank input returns a fixed warm opener with no Claude call; a missing key or
 * a failed call returns an in-character apology with {@code ok=false} (never a 500). parse/match are
 * already graceful, so even a parse failure still yields venues for Iris to talk about.
 */
@Component
public class IrisHost {

    private static final Logger log = LoggerFactory.getLogger(IrisHost.class);

    /** Same id the parser uses, so the two stay consistent. Dateless id is canonical for 4.6+. */
    private static final String IRIS_MODEL = "claude-sonnet-4-6";
    /** Creative reply, not extraction: warmer than the parser's 0.0 so her voice has life. */
    private static final double TEMPERATURE = 0.8;
    private static final int PREVIEW_LEN = 60;

    /**
     * Hidden token the model appends when the guest confirms a booking, carrying the id of the
     * venue Iris actually recommended: {@code [[BOOKING_CONFIRMED:venue-id]]}. Stripped before the
     * guest sees it, and used to fire the ops brief against the right venue (not the re-matched top,
     * which can drift). The colon+id is optional in the pattern so a legacy/empty marker still
     * detects and falls back gracefully. Double brackets keep normal prose from tripping it. */
    private static final Pattern BOOKING_MARKER =
            Pattern.compile("\\[\\[BOOKING_CONFIRMED(?::([^\\]]*))?\\]\\]");

    /**
     * Authorship-question detector for the "who built me" easter egg. Fires on "who BUILT/MADE/...
     * you|iris", "your maker|creator|...", or "who's behind you|iris" — but deliberately NOT on
     * "make" (so "who makes the best cocktail" and "can you make a booking" do NOT trigger), and
     * NOT on a bare "who are you" (identity, not authorship).
     */
    private static final Pattern MAKER_QUESTION = Pattern.compile(
            "(?i)("
            + "\\bwho\\b[\\w'\\s]{0,25}\\b(built|made|created|designed|developed|coded|programmed|invented|wrote)\\b[\\w'\\s]{0,15}\\b(you|iris|u)\\b"
            + "|\\byour\\s+(maker|creator|developer|designer|builder)\\b"
            + "|\\b(who'?s|who\\s+is|what'?s|what\\s+is)\\s+behind\\s+(you|iris)\\b"
            + ")");

    private static final String EMPTY_OPENER =
            "Hi, I'm Iris, your guide for tonight. Tell me about the night you've got in mind, "
            + "who's coming, the occasion, the kind of mood you're after, and I'll point you "
            + "somewhere that fits.";

    private static final String FAILURE_LINE =
            "Apologies, I lost my train of thought for a second there. Tell me about your night "
            + "again and I'll find you the right room.";

    private final ChatClient chatClient;
    private final GuestIntentParser parser;
    private final VenueMatcher matcher;
    private final IrisContextBuilder contextBuilder;
    private final BookingNotifier bookingNotifier;
    private final VenueDataLoader loader;
    private final String apiKey;
    private final String promptTemplate;

    public IrisHost(
            ChatClient.Builder chatClientBuilder,
            GuestIntentParser parser,
            VenueMatcher matcher,
            IrisContextBuilder contextBuilder,
            BookingNotifier bookingNotifier,
            VenueDataLoader loader,
            @Value("${spring.ai.anthropic.api-key:}") String apiKey,
            @Value("classpath:prompts/iris-system-prompt.txt") Resource systemPrompt) {
        this.chatClient = chatClientBuilder.build();
        this.parser = parser;
        this.matcher = matcher;
        this.contextBuilder = contextBuilder;
        this.bookingNotifier = bookingNotifier;
        this.loader = loader;
        this.apiKey = apiKey;
        this.promptTemplate = read(systemPrompt);
    }

    /**
     * The running conversation -> Iris's next reply. Stateless: the client sends the whole
     * transcript each turn. Never throws.
     *
     * Each turn re-derives intent from the ACCUMULATED guest text (all guest turns joined), so a
     * mid-chat change like "actually make it 10" updates the parse and re-ranks the venues, while
     * the full transcript in the prompt lets Iris react in voice rather than restart cold.
     */
    public Reply reply(List<ChatTurn> messages) {
        if (messages == null || messages.isEmpty()) {
            log.info("POST /api/chat (no messages) -> fixed opener, no Claude call");
            return new Reply(EMPTY_OPENER, true);
        }

        ChatTurn last = messages.getLast();
        if (last == null || !last.isGuest() || last.text() == null || last.text().isBlank()) {
            log.info("POST /api/chat (last turn not a usable guest message) -> fixed opener, no Claude call");
            return new Reply(EMPTY_OPENER, true);
        }
        String latestGuest = last.text().strip();

        // Intent is everything the guest has said, in order. Iris's turns describe nothing about
        // what THEY want, so they're excluded from the parse.
        String accumulatedGuestText = messages.stream()
                .filter(t -> t != null && t.isGuest() && t.text() != null && !t.text().isBlank())
                .map(t -> t.text().strip())
                .collect(Collectors.joining("\n"));

        GuestRequest interpreted = parser.parse(accumulatedGuestText);
        List<ScoredVenue> ranked = matcher.match(interpreted);

        // Dynamic per-turn context (none of this lives in the persona .txt): the booking-signal
        // instruction every turn, and the maker block ONLY when the guest asked who built Iris.
        boolean makerAsked = MAKER_QUESTION.matcher(latestGuest).find();
        StringBuilder dynamic = new StringBuilder();
        if (makerAsked) {
            dynamic.append(contextBuilder.aboutMaker()).append("\n\n");
        }
        dynamic.append(contextBuilder.bookingInstruction()).append("\n\n")
               .append(contextBuilder.conversationHistory(messages));

        String system = promptTemplate
                .replace("{{INTERPRETED_INTENT}}", contextBuilder.interpretedIntent(interpreted))
                .replace("{{RANKED_VENUES_WITH_PROSE}}", contextBuilder.rankedVenuesWithProse(ranked))
                .replace("{{MENUS}}", contextBuilder.menus(ranked))
                .replace("{{CONVERSATION_HISTORY}}", dynamic.toString());

        if (apiKey == null || apiKey.isBlank()) {
            log.warn("POST /api/chat turns={} -> no API key configured, returning graceful line", messages.size());
            return new Reply(FAILURE_LINE, false);
        }

        try {
            String raw = chatClient.prompt()
                    .options(ChatOptions.builder().model(IRIS_MODEL).temperature(TEMPERATURE))
                    .system(system)
                    .user(latestGuest)
                    .call()
                    .content();
            String text = raw == null ? "" : raw;

            // Booking signal: if the model emitted the hidden marker, capture the venue id it
            // carries, strip the whole marker from the guest-facing text (so the guest never sees
            // it), and fire the ops brief against THAT venue server-side.
            Matcher mk = BOOKING_MARKER.matcher(text);
            boolean bookingConfirmed = mk.find();
            if (bookingConfirmed) {
                String markedVenueId = mk.group(1) == null ? null : mk.group(1).trim();
                text = BOOKING_MARKER.matcher(text).replaceAll(" ").replaceAll("[ \\t]+\n", "\n").strip();
                fireOpsBrief(markedVenueId, interpreted, ranked);
            }

            String topVenue = ranked.isEmpty() ? "none" : ranked.getFirst().venue().id();
            log.info("POST /api/chat turns={} \"{}\" -> occasions={} vibes={} size={} city={} | top={} | maker={} booking={} | replyLen={}",
                    messages.size(), preview(latestGuest), interpreted.occasions(), interpreted.vibes(),
                    interpreted.groupSize(), interpreted.city(), topVenue, makerAsked, bookingConfirmed, text.length());
            return new Reply(text, true);
        } catch (Exception e) {
            log.warn("POST /api/chat turns={} -> Claude call failed ({}), returning graceful line",
                    messages.size(), e.getClass().getSimpleName(), e);
            return new Reply(FAILURE_LINE, false);
        }
    }

    /**
     * Build an ops brief from the current intent + the venue Iris named (resolved from the marker's
     * id). Falls back to the re-matched top venue if the marked id is missing/blank or unknown, so a
     * malformed id never breaks the booking path; the occasion/size/city come from interpreted intent.
     */
    private void fireOpsBrief(String markedVenueId, GuestRequest interpreted, List<ScoredVenue> ranked) {
        Venue chosen = (markedVenueId == null || markedVenueId.isBlank())
                ? null : loader.venueById(markedVenueId);
        if (chosen == null) {
            if (markedVenueId == null || markedVenueId.isBlank()) {
                log.warn("OPS BRIEF: booking marker carried no venue id, falling back to top-ranked venue");
            } else {
                log.warn("OPS BRIEF: marker venue id '{}' did not resolve, falling back to top-ranked venue", markedVenueId);
            }
            chosen = ranked.isEmpty() ? null : ranked.getFirst().venue();
        }

        String venueId = chosen == null ? null : chosen.id();
        String venueName = chosen == null ? null : chosen.name();

        String occasions = interpreted.occasions() == null || interpreted.occasions().isEmpty()
                ? "a night out" : String.join(", ", interpreted.occasions());
        String size = interpreted.groupSize() == null || interpreted.groupSize().isBlank()
                ? "unspecified size" : interpreted.groupSize();
        String where = venueName == null ? "a venue to be confirmed" : venueName;
        String city = interpreted.city() == null || interpreted.city().isBlank() ? "" : " in " + interpreted.city();
        String vibes = interpreted.vibes() == null || interpreted.vibes().isEmpty()
                ? "" : " Vibes: " + String.join(", ", interpreted.vibes()) + ".";
        String summary = "Party (" + size + ") for " + occasions + " at " + where + city + "." + vibes;

        bookingNotifier.sendOpsBrief(new OpsBrief(
                venueId, venueName, interpreted.occasions(), interpreted.vibes(),
                interpreted.groupSize(), interpreted.city(), summary));
    }

    /** Iris's reply plus whether the round-trip succeeded (drives the controller's response shape). */
    public record Reply(String text, boolean ok) {}

    private static String preview(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= PREVIEW_LEN ? oneLine : oneLine.substring(0, PREVIEW_LEN) + "...";
    }

    private static String read(Resource resource) {
        try {
            return StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load Iris system prompt: " + resource, e);
        }
    }
}
