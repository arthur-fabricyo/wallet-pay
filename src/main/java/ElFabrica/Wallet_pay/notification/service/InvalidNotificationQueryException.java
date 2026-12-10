package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.common.error.BusinessException;
import ElFabrica.Wallet_pay.common.error.ErrorCode;

public class InvalidNotificationQueryException extends BusinessException {

    public InvalidNotificationQueryException(String message) {
        super(ErrorCode.INVALID_PARAMETER, message);
    }
}
