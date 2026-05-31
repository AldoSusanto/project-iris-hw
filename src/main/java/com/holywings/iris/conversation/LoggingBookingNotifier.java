package com.holywings.iris.conversation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * v0 stub {@link BookingNotifier}: logs the ops brief and does nothing else. The clean seam for a
 * real email/webhook later, just swap this bean. No external side effects, so it is safe in any
 * environment (including a keyless boot).
 */
@Component
public class LoggingBookingNotifier implements BookingNotifier {

    private static final Logger log = LoggerFactory.getLogger(LoggingBookingNotifier.class);

    @Override
    public void sendOpsBrief(OpsBrief brief) {
        String venue = brief.venueName() == null || brief.venueName().isBlank() ? "(no venue)" : brief.venueName();
        log.info("OPS BRIEF → {}: {}", venue, brief.summary());
        log.info("OPS BRIEF detail: venueId={} occasions={} vibes={} groupSize={} city={}",
                brief.venueId(), brief.occasions(), brief.vibes(), brief.groupSize(), brief.city());
    }
}
