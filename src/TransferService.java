package com.rikkeipay.service;

import io.langfuse.client.LangfuseClient;
import io.langfuse.client.model.Trace;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final LangfuseClient langfuseClient;

    public void processTransfer(
            String userId,
            String sessionId,
            String toAccount,
            BigDecimal amount
    ) {

        String maskedUserId = maskUserId(userId);
        String maskedAccount = maskAccount(toAccount);

        Trace trace = langfuseClient.trace(
                new Trace()
                        .name("bank-transfer")
                        .userId(userId)
                        .sessionId(sessionId)
                        .input(
                                "Transfer request: " +
                                        "user=" + maskedUserId +
                                        ", toAccount=" + maskedAccount +
                                        ", amount=" + amount
                        )
        );

        try {

            System.out.println("Processing transfer...");

            // TODO:
            // Thực hiện logic chuyển tiền thực tế ở đây.

            trace.output(
                    "Transfer successful: " +
                            "user=" + maskedUserId +
                            ", toAccount=" + maskedAccount +
                            ", amount=" + amount
            );

        } catch (Exception ex) {

            trace.output(
                    "Transfer failed: " +
                            "user=" + maskedUserId +
                            ", toAccount=" + maskedAccount
            );

            throw ex;
        }
    }

    private String maskUserId(String userId) {

        if (userId == null || userId.isBlank()) {
            return "UNKNOWN";
        }

        if (userId.length() <= 2) {
            return "**";
        }

        return userId.charAt(0)
                + "***"
                + userId.charAt(userId.length() - 1);
    }

    private String maskAccount(String account) {

        if (account == null || account.isBlank()) {
            return "UNKNOWN";
        }

        if (account.length() <= 4) {
            return "****";
        }

        int visibleDigits = 4;

        return "*".repeat(account.length() - visibleDigits)
                + account.substring(account.length() - visibleDigits);
    }
}