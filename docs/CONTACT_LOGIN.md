# 手机号登录与入会简化

V24 增加已验证登录手机号、邮箱和昵称唯一占用表，不修改既有迁移、不重建账号。旧个人资料里的电话不等于已验证手机号。现有重复昵称不自动改名；不能继续注册或改用这样的重复昵称。需要排查历史冲突时，可由本地有权维护人员运行：

```sql
select lower(btrim(nickname)) as nickname_key, count(*) as holders
from user_profiles group by 1 having count(*) > 1;
```

当前注册不要求短信验证码。注册填写的手机号可用来登录，但处于未验证状态；V25 区分登记手机号和已验证手机号，只有后者可接收找回密码验证码。邮箱仍须验证后可用于登录和找回。原自定义账号登录入口已移除，旧格式请求不受支持。联系方式不公开。

## 本机与上线配置

注册不依赖发送服务；只有绑定验证和找回密码需要对应的发送渠道。没有配置时这些验证码接口返回 503，不返回验证码，也不接受跳过验证。下列是**变量名**，不要把实际凭据写进 Git。

- 短信：`APP_AUTH_SMS_SECRET_ID`、`APP_AUTH_SMS_SECRET_KEY`、`APP_AUTH_SMS_APP_ID`、`APP_AUTH_SMS_SIGN`、`APP_AUTH_SMS_TEMPLATE_ID`，可选 `APP_AUTH_SMS_REGION`（默认广州）。使用腾讯云短信，配置已审核的验证码模板，模板只接收一个参数（验证码），有效期文案写 5 分钟。
- 邮件：`SPRING_MAIL_HOST`、`SPRING_MAIL_PORT`、`SPRING_MAIL_USERNAME`、`SPRING_MAIL_PASSWORD`、`APP_AUTH_MAIL_FROM`。按服务商配置 SMTP 的认证和必需 TLS，例如在 587 端口启用 `mail.smtp.auth=true` 和 `mail.smtp.starttls.required=true`，或按服务商文档使用 SMTP over TLS。
- 已有发送网关时可用 `APP_AUTH_CODE_RELAY_URL`、`APP_AUTH_CODE_RELAY_TOKEN` 覆盖两种发送渠道。服务端以 Bearer Token POST JSON `{channel,destination,code,purpose}`，网关发送成功后才返回 2xx。URL 必须是 HTTPS，本机回环联调可用 HTTP。客户端不会接触网关地址、凭据或未发送的验证码。

前端验证码用于绑定或找回，两种用途不能互用。挑战 5 分钟过期，限 5 次尝试，成功后一次性消费。找回密码异步发送，响应不会说明号码是否已验证。部署反向代理时，应用读取 `getRemoteAddr()`，只有配置了可信代理转发才应使用最终客户端地址做发送限流，不能信任任意客户端自带的转发头。

自动化联调使用隔离数据库；验证绑定与找回时再使用测试发送端。早期基于用户名的本地脚本不能提交旧格式，需使用手机号注册和登录。
