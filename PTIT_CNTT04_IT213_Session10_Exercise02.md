1. Phân tích lỗi trong code cũ
   Lỗi 1 — Hardcode API Key

Code cũ:

return new LangfuseClient(
"pk-lf-1234567890abcdef",
"sk-lf-0987654321fedcba",
"https://cloud.langfuse.com"
);

Đây là lỗi bảo mật nghiêm trọng vì secret key nằm trực tiếp trong source code.

Nếu source được:

commit lên Git,
push lên GitHub,
chia sẻ cho developer khác,
xuất hiện trong log/build artifact,

thì secret có thể bị lộ.

Cách sửa: lấy secret từ application.yml, nhưng giá trị thực tế tiếp tục lấy từ environment variable/secret manager, không commit secret thật vào Git.

Lỗi 2 — Gửi PII và dữ liệu tài chính dạng plain-text

Code cũ:

.input("User " + user + " chuyển tiền cho " + toAccount + " số tiền " + amount)

và:

trace.output(
"Thành công chuyển khoản " + amount +
" từ " + user +
" sang " + toAccount
);

Trace có thể chứa:

username/user identifier;
số tài khoản;
số tiền giao dịch;
thông tin liên kết giữa người gửi và người nhận.

Đây là dữ liệu nhạy cảm không nên gửi nguyên bản lên hệ thống telemetry.

Cách sửa: mask trước khi đưa vào Langfuse.

Ví dụ:

Nguyễn Văn A → N*** A
012345678901 → ********8901

Và tốt hơn nữa, không đưa số tài khoản đầy đủ vào trace.

Lỗi 3 — Không có userId

Trace chỉ có:

.name("bank-transfer")

nhưng không thiết lập định danh người dùng.

Khi có hàng nghìn giao dịch, rất khó truy vấn:

"Tất cả giao dịch của user X nằm ở đâu?"

Cần gắn:

userId

vào trace.

Lỗi 4 — Không có sessionId

Một khách hàng có thể thực hiện nhiều thao tác trong cùng một phiên.

Nếu không có:

sessionId

thì việc gom các trace thuộc cùng một phiên giao dịch sẽ khó khăn.

Nên mỗi request truyền vào:

sessionId
userId

và gắn chúng vào trace.

Lỗi 5 — Dùng field injection

Code cũ:

@Autowired
private LangfuseClient langfuseClient;

Nên chuyển sang constructor injection.

Điều này giúp:

dependency rõ ràng;
dễ unit test;
tránh field mutable;
phù hợp với Spring dependency injection hiện đại.
Lỗi 6 — Dùng double cho tiền

Code:

double amount

không phù hợp cho tiền tệ vì double có thể gây sai số floating-point.

Nên dùng:

BigDecimal amount

cho số tiền giao dịch.

2. Thiết kế sau khi refactor

Luồng mới:

Client
│
│ sessionId + userId + transfer
▼
TransferService
│
├── Mask user
├── Mask account
├── Không gửi PII raw
│
▼
Langfuse Trace
│
├── name
├── userId
├── sessionId
├── masked input
└── masked output

API key:

Environment Variable
│
▼
application.yml
│
▼
@ConfigurationProperties
│
▼
LangfuseConfig
│
▼
LangfuseClient
3. LangfuseProperties.java

Ngoài hai class mà đề yêu cầu, mình khuyên tạo thêm một class ConfigurationProperties riêng để cấu hình sạch và đúng bản chất Spring Boot.

package com.rikkeipay.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "langfuse")
public class LangfuseProperties {

    private String publicKey;
    private String secretKey;
    private String host;
}
4. LangfuseConfig.java sau refactor
   package com.rikkeipay.config;

import io.langfuse.client.LangfuseClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LangfuseProperties.class)
public class LangfuseConfig {

    @Bean
    public LangfuseClient langfuseClient(LangfuseProperties properties) {

        return new LangfuseClient(
                properties.getPublicKey(),
                properties.getSecretKey(),
                properties.getHost()
        );
    }
}
Điểm cải thiện

Không còn:

"pk-lf-..."
"sk-lf-..."

trong Java.

LangfuseConfig chỉ chịu trách nhiệm tạo bean.

Cấu hình được tách khỏi code.

5. TransferService.java sau refactor

Ví dụ dưới đây sử dụng BigDecimal, đồng thời mask dữ liệu trước khi đưa vào telemetry:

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

Ví dụ:

userId:
NGUYENVANA
↓
N*******A

và:

012345678901
↓
********8901
6. application.yml

Không nên viết secret thật:

langfuse:
public-key: pk-lf-xxxxx
secret-key: sk-lf-xxxxx

mà nên sử dụng environment variables:

spring:
application:
name: rikkeipay-assistant

langfuse:
public-key: ${LANGFUSE_PUBLIC_KEY}
secret-key: ${LANGFUSE_SECRET_KEY}
host: ${LANGFUSE_HOST:https://cloud.langfuse.com}

Trong môi trường production:

LANGFUSE_PUBLIC_KEY
LANGFUSE_SECRET_KEY
LANGFUSE_HOST

được cấu hình bởi hệ thống deployment/secret manager.

Không commit giá trị LANGFUSE_SECRET_KEY thật vào Git.

7. Ví dụ gọi Service

Thay vì API cũ:

processTransfer(
String user,
String toAccount,
double amount
)

nên dùng:

processTransfer(
"user-12345",
"session-abc-001",
"012345678901",
new BigDecimal("1500000")
);

Langfuse sẽ có thông tin định danh:

Trace
├── name: bank-transfer
├── userId: user-12345
├── sessionId: session-abc-001
├── input:
│   ├── user: masked
│   ├── account: masked
│   └── amount
└── output:
├── account: masked
└── amount

Như vậy có thể truy vấn tập trung theo:

userId
sessionId
trace name

mà không cần đưa số tài khoản đầy đủ vào telemetry.