package org.opensourcepingpong.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import com.tencentcloudapi.common.Credential;
import com.tencentcloudapi.common.profile.ClientProfile;
import com.tencentcloudapi.common.profile.HttpProfile;
import com.tencentcloudapi.sms.v20210111.SmsClient;
import com.tencentcloudapi.sms.v20210111.models.SendSmsRequest;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;

@Component
class ContactCodeRelay {
    private final URI url;
    private final String token;
    private final RestClient client;
    private final SmsClient sms;
    private final String appId, sign, template, from;
    private final ObjectProvider<JavaMailSender> mail;

    ContactCodeRelay(@Value("${app.auth.code-relay-url:}") String endpoint,
                     @Value("${app.auth.code-relay-token:}") String token, Environment env, ObjectProvider<JavaMailSender> mail) {
        this.url = endpoint.isBlank() ? null : URI.create(endpoint);
        this.token = token;
        if (url != null && (url.getHost() == null || url.getUserInfo() != null || url.getQuery() != null
            || !("https".equals(url.getScheme()) || ("http".equals(url.getScheme())
                && ("127.0.0.1".equals(url.getHost()) || "localhost".equals(url.getHost())))))) {
            throw new IllegalArgumentException("Verification relay must use HTTPS or local loopback HTTP");
        }
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).build();
        this.mail = mail;
        from = env.getProperty("APP_AUTH_MAIL_FROM", "");
        appId = env.getProperty("APP_AUTH_SMS_APP_ID", "");
        sign = env.getProperty("APP_AUTH_SMS_SIGN", "");
        template = env.getProperty("APP_AUTH_SMS_TEMPLATE_ID", "");
        String secretId = env.getProperty("APP_AUTH_SMS_SECRET_ID", "");
        String secretKey = env.getProperty("APP_AUTH_SMS_SECRET_KEY", "");
        if (secretId.isBlank() || secretKey.isBlank() || appId.isBlank() || sign.isBlank() || template.isBlank()) sms = null;
        else {
            var http = new HttpProfile();
            http.setConnTimeout(4); http.setReadTimeout(5); http.setWriteTimeout(5);
            var profile = new ClientProfile(); profile.setHttpProfile(http);
            sms = new SmsClient(new Credential(secretId,secretKey),env.getProperty("APP_AUTH_SMS_REGION","ap-guangzhou"),profile);
        }
    }

    void requireConfigured(String destination) {
        if (hasRelay()) return;
        if (destination.contains("@") ? from.isBlank() || mail.getIfAvailable()==null : sms==null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "AUTH_VERIFICATION_UNAVAILABLE", "暂未开通验证码发送服务，请联系开源乓协管理人员");
        }
    }
    private boolean hasRelay() { return url!=null && !token.isBlank(); }

    void send(String channel, String destination, String code, String purpose) {
        try {
            if (hasRelay()) {
                var result = client.post().uri(url).headers(headers -> headers.setBearerAuth(token))
                    .body(Map.of("channel", channel, "destination", destination, "code", code, "purpose", purpose))
                    .retrieve().toBodilessEntity();
                if (!result.getStatusCode().is2xxSuccessful()) throw new IllegalStateException("Relay did not accept the message");
            } else if ("email".equals(channel)) {
                var message=new SimpleMailMessage();
                message.setFrom(from); message.setTo(destination); message.setSubject("开源乓协验证码");
                message.setText("你的验证码是 "+code+"，5 分钟内有效。请勿将验证码告诉其他人。若非本人操作，可忽略此邮件。");
                mail.getObject().send(message);
            } else {
                var request=new SendSmsRequest();
                request.setPhoneNumberSet(new String[]{destination}); request.setSmsSdkAppId(appId);
                request.setSignName(sign); request.setTemplateId(template); request.setTemplateParamSet(new String[]{code});
                var statuses=sms.SendSms(request).getSendStatusSet();
                if (statuses==null || statuses.length!=1 || !"Ok".equals(statuses[0].getCode())) throw new IllegalStateException("SMS not accepted");
            }
        } catch (Exception failure) {
            // Never include provider bodies or the request details in logs or responses.
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_VERIFICATION_UNAVAILABLE", "暂时无法发送验证码，请稍后再试");
        }
    }
}
