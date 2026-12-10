package ElFabrica.Wallet_pay.notification.service;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/** Formatting shared by the notification handlers: money, date and user-controlled names. */
final class NotificationText {

    /** Used in place of a counterpart whose user record no longer exists. */
    static final String UNKNOWN_USER = "um usuário do Wallet Pay";

    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("America/Sao_Paulo"));
    /** C0/C1 controls (U+0085 included) plus the Unicode line and paragraph separators (U+2028, U+2029). */
    private static final Pattern LINE_BREAKING = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]+");

    private NotificationText() {
    }

    /** Names are user-controlled: flatten anything that breaks a line so they stay on one line in any channel. */
    static String displayName(String name) {
        return LINE_BREAKING.matcher(name).replaceAll(" ").trim();
    }

    static String brl(String amount) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(PT_BR));
        return "R$ " + format.format(new BigDecimal(amount));
    }

    static String dateTime(Instant instant) {
        return DATE_TIME.format(instant);
    }
}
