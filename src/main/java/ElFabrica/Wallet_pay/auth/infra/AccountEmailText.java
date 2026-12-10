package ElFabrica.Wallet_pay.auth.infra;

/** Durations written the way the account e-mails say them. */
final class AccountEmailText {

    private AccountEmailText() {
    }

    static String hours(long hours) {
        return hours == 1 ? "1 hora" : hours + " horas";
    }

    static String minutes(long minutes) {
        if (minutes % 60 == 0) {
            return hours(minutes / 60);
        }
        return minutes == 1 ? "1 minuto" : minutes + " minutos";
    }
}
