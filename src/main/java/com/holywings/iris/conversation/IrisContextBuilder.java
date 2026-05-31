package com.holywings.iris.conversation;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.filter.ScoredVenue;
import com.holywings.iris.loader.VenueDataLoader;
import com.holywings.iris.model.MenuItem;
import com.holywings.iris.model.Venue;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Builds the live context blocks that get substituted into Iris's system-prompt template.
 *
 * The reply quality depends on giving Iris the RIGHT prose, so this reads the FULL {@link Venue}
 * objects via {@link ScoredVenue#venue()} (NOT the trimmed web {@code MatchResponse.Match}, which
 * deliberately drops the prose fields). Every prose/menu field may be absent, so every line is
 * null/blank-safe: a missing field is omitted cleanly rather than leaking "null" into the prompt.
 * No em dashes appear in the injected text either, so nothing nudges Iris toward one.
 */
@Component
public class IrisContextBuilder {

    private final VenueDataLoader loader;

    public IrisContextBuilder(VenueDataLoader loader) {
        this.loader = loader;
    }

    /** A short, readable summary of what the parser understood. */
    public String interpretedIntent(GuestRequest r) {
        if (r == null) {
            return "Nothing specific yet.";
        }
        String occasions = listOrNone(r.occasions());
        String vibes = listOrNone(r.vibes());
        String size = blankToNone(r.groupSize());
        String city = r.city() == null || r.city().isBlank() ? "(none given)" : r.city().strip();
        return "occasions: " + occasions
                + " | vibes: " + vibes
                + " | group size: " + size
                + " | city: " + city;
    }

    /** Best-first venue blocks with the prose Iris speaks from. Internal-only fields are labelled
     *  so the model can use them; the system prompt instructs her not to recite the labels. */
    public String rankedVenuesWithProse(List<ScoredVenue> ranked) {
        if (ranked == null || ranked.isEmpty()) {
            return "No venues matched. Be honest with the guest and point them elsewhere kindly.";
        }
        StringBuilder sb = new StringBuilder();
        int n = 1;
        for (ScoredVenue sv : ranked) {
            Venue v = sv.venue();
            sb.append("Venue ").append(n).append(n == 1 ? " (best match):" : ":").append("\n");
            addLine(sb, "Id", v.id());
            addLine(sb, "Name", v.name());
            addLine(sb, "Area", v.area());
            sb.append("  Score: ").append(sv.score()).append("\n");
            addLine(sb, "Matched reasons", joinList(sv.matchedReasons()));
            addLine(sb, "The wow line", v.theWowLine());
            addLine(sb, "Concept", v.concept());
            addLine(sb, "Room feel", v.roomFeel());
            addLine(sb, "Music", v.music());
            addLine(sb, "Energy curve", energyCurve(v));
            addLine(sb, "Seating", seating(v));
            addLine(sb, "Capacity feel", v.capacityFeel());
            addLine(sb, "Price feel", v.priceFeel());
            addLine(sb, "Signature", v.signature());
            addLine(sb, "Iris match reasoning", v.irisMatchReasoning());
            addLine(sb, "Iris upsell gate", v.irisUpsellGate());
            addLine(sb, "Iris EQ notes", v.irisEqNotes());
            addLine(sb, "Practical notes", v.practicalNotes());
            sb.append("\n");
            n++;
        }
        return sb.toString().strip();
    }

    /** Menu items for each ranked venue, grouped by venue. Venues with no menu are omitted. */
    public String menus(List<ScoredVenue> ranked) {
        if (ranked == null || ranked.isEmpty()) {
            return "No menus to show.";
        }
        StringBuilder sb = new StringBuilder();
        for (ScoredVenue sv : ranked) {
            Venue v = sv.venue();
            List<MenuItem> items = loader.menuFor(v.id());
            if (items == null || items.isEmpty()) {
                continue;
            }
            sb.append(v.name()).append(":\n");
            for (MenuItem item : items) {
                sb.append("  - ").append(deDash(safe(item.name())));
                String meta = menuMeta(item);
                if (!meta.isBlank()) {
                    sb.append(" (").append(meta).append(")");
                }
                if (item.description() != null && !item.description().isBlank()) {
                    sb.append(": ").append(deDash(item.description().strip()));
                }
                sb.append(" [IDR ").append(String.format(Locale.US, "%,d", item.priceIdr())).append("]");
                String tags = joinList(item.tags());
                if (tags != null) {
                    sb.append(" tags: ").append(tags);
                }
                sb.append("\n");
            }
            sb.append("\n");
        }
        String out = sb.toString().strip();
        return out.isBlank() ? "No menus to show." : out;
    }

    /**
     * Render the running transcript for {@code {{CONVERSATION_HISTORY}}} as readable dialogue,
     * de-dashed (the guest's words may contain em dashes that would otherwise prime the model).
     *
     * When Iris has already spoken at least once, we prepend a short DYNAMIC note enforcing the
     * "at most one clarifying question across the conversation" discipline. It lives here, in the
     * per-turn context, NOT in the permanent system-prompt .txt (which stays clean and general).
     */
    public String conversationHistory(List<ChatTurn> messages) {
        if (messages == null || messages.isEmpty()) {
            return "(First turn, no prior history.)";
        }
        StringBuilder sb = new StringBuilder();
        boolean irisHasSpoken = messages.stream().anyMatch(t -> t != null && t.isIris());
        if (irisHasSpoken) {
            sb.append("(You are mid-conversation and have already used your one clarifying question. ")
              .append("Do not ask another, and do not end your reply with a question that makes the ")
              .append("guest pick a city, area, or vibe. Even if the city is unknown, commit now: ")
              .append("recommend the single best venue from the list provided and offer one ")
              .append("alternative as your hedge.)\n\n");
        }
        for (ChatTurn t : messages) {
            if (t == null || t.text() == null || t.text().isBlank()) {
                continue;
            }
            String speaker = t.isIris() ? "Iris" : "Guest";
            sb.append(speaker).append(": ").append(deDash(t.text().strip())).append("\n");
        }
        return sb.toString().strip();
    }

    /**
     * Dynamic per-turn instruction (NOT in the persona .txt) that lets the model SIGNAL a booking
     * rather than us guessing from keywords: when the guest clearly confirms, Iris confirms warmly
     * AND emits a hidden marker that {@link IrisHost} strips and acts on. Present every turn.
     */
    public String bookingInstruction() {
        return "(BOOKING SIGNAL: If, and only if, the guest has clearly confirmed in their latest "
                + "message that they want to book or lock it in, do two things. First, reply warmly "
                + "that you have passed their details and the occasion to the venue team so the room "
                + "will be ready for them. Second, put a token on its own line as the very last line "
                + "of your reply, in the exact form [[BOOKING_CONFIRMED:venue-id]], where venue-id is "
                + "the Id of the venue you actually recommended to them in this conversation (each "
                + "venue's Id is given in its context block above, copy it exactly). That token is "
                + "for the system only, so never mention it, explain it, or reference it in your "
                + "words. If the guest has not clearly confirmed a booking this turn, do not output "
                + "the token at all.)";
    }

    /**
     * The "about your maker" easter egg, injected ONLY when {@link IrisHost} detects an authorship
     * question. Kept out of the persona .txt on purpose so Iris never volunteers it unprompted.
     * Facts + tone guidance; she speaks it in her own voice, not as a recited bio.
     */
    public String aboutMaker() {
        return "(ABOUT YOUR MAKER: the guest just asked who built you, so answer this once, in "
                + "character, then steer back to their night. Your maker is Aldo. Talk about him "
                + "warmly and a little proud, like you take after him. He is the kind of builder who "
                + "gets the whole picture, you never have to spell out every step for him as if he "
                + "were a robot, he sees what you are actually going for. And he builds for people, "
                + "he is good at working out what someone genuinely wants and then solving exactly "
                + "that. That is why you read guests the way you do, you got it from him. Keep it to "
                + "one short charming beat. No resume, no contact details, no call to action. Then "
                + "pivot naturally back to helping with their night. Stay fully in character and do "
                + "not break the fourth wall about being an AI.)";
    }

    // ---- helpers (all null/blank-safe) ----

    private static String menuMeta(MenuItem item) {
        StringBuilder m = new StringBuilder();
        if (item.category() != null && !item.category().isBlank()) {
            m.append(item.category().strip());
        }
        if (item.serves() != null && !item.serves().isBlank()) {
            if (m.length() > 0) {
                m.append(", ");
            }
            m.append("serves ").append(item.serves().strip());
        }
        return m.toString();
    }

    private static String energyCurve(Venue v) {
        if (v.energyCurve() == null) {
            return null;
        }
        String early = v.energyCurve().early();
        String peak = v.energyCurve().peak();
        StringBuilder sb = new StringBuilder();
        if (early != null && !early.isBlank()) {
            sb.append("early ").append(early.strip());
        }
        if (peak != null && !peak.isBlank()) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append("peak ").append(peak.strip());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static String seating(Venue v) {
        if (v.seating() == null) {
            return null;
        }
        Venue.Seating s = v.seating();
        StringBuilder sb = new StringBuilder();
        StringBuilder opts = new StringBuilder();
        if (s.hasBooths()) {
            opts.append("booths");
        }
        if (s.hasBar()) {
            opts.append(opts.length() > 0 ? ", " : "").append("bar");
        }
        if (s.hasOutdoor()) {
            opts.append(opts.length() > 0 ? ", " : "").append("outdoor");
        }
        if (opts.length() > 0) {
            sb.append(opts);
        }
        if (s.bestTableNote() != null && !s.bestTableNote().isBlank()) {
            if (sb.length() > 0) {
                sb.append(". ");
            }
            sb.append("Best table: ").append(s.bestTableNote().strip());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static void addLine(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append("  ").append(label).append(": ").append(deDash(value.strip())).append("\n");
        }
    }

    /**
     * Strip em dashes (U+2014) and en dashes (U+2013) from injected prose, replacing them with a
     * comma. The venue prose and wow-lines are written with em dashes; injecting them verbatim
     * primes the model to echo them, which violates Iris's hard "never use an em dash" rule. We
     * de-prime the context here. Regular hyphen-minus is left ALONE so vocabulary ("high-energy",
     * "date-romantic") and ranges ("serves 2-3") are untouched.
     */
    private static String deDash(String s) {
        return s == null ? null : s.replaceAll("\\s*[—–]\\s*", ", ");
    }

    private static String joinList(List<String> xs) {
        return (xs == null || xs.isEmpty()) ? null : String.join(", ", xs);
    }

    private static String listOrNone(List<String> xs) {
        String j = joinList(xs);
        return j == null ? "(none)" : j;
    }

    private static String blankToNone(String s) {
        return (s == null || s.isBlank()) ? "(not specified)" : s.strip();
    }

    private static String safe(String s) {
        return s == null ? "" : s.strip();
    }
}
