package ElFabrica.Wallet_pay.notification;

/**
 * What a notification is about; the user can mute a type across every channel. The notification is still kept in the
 * history. {@code TRANSFER_SENT} cannot be muted: it is the user's alert that money left the account.
 */
public enum NotificationType {
    TRANSFER_SENT(false),
    TRANSFER_RECEIVED(true),
    DEPOSIT_COMPLETED(true);

    private final boolean userControllable;

    NotificationType(boolean userControllable) {
        this.userControllable = userControllable;
    }

    public boolean userControllable() {
        return userControllable;
    }

    /** Every type starts enabled. */
    public boolean defaultEnabled() {
        return true;
    }

    /** The type of a {@link Notification#kind()}; kinds are the type names. */
    public static NotificationType of(String kind) {
        return valueOf(kind);
    }
}
