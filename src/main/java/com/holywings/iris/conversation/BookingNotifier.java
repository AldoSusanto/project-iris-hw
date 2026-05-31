package com.holywings.iris.conversation;

/**
 * Seam for handing a confirmed booking to the venue team. v0 ({@link LoggingBookingNotifier}) just
 * logs the brief; a real email/webhook implementation can replace the bean with no change to
 * {@link IrisHost}, which only depends on this interface.
 */
public interface BookingNotifier {

    void sendOpsBrief(OpsBrief brief);
}
