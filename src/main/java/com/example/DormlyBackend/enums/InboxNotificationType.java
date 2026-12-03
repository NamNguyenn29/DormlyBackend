package com.example.DormlyBackend.enums;

/** Kind of an entry in a user's inbox. Clients must tolerate values added later. */
public enum InboxNotificationType {
    /** A notice written and sent by staff. */
    GENERAL,
    /** A public incident update delivered to this account. */
    INCIDENT
}
