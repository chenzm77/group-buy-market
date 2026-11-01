package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.aliyun.dypnsapi20170525.Client;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponse;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponseBody;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeResponse;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeResponseBody;
import com.aliyun.tea.TeaException;
import com.aliyun.teautil.models.RuntimeOptions;
import com.github.chenzm77.auth.domain.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Slf4j
@Component
public class AliyunPnvsSmsVerifyProvider implements SmsVerifyProvider {

    @Resource
    private Client aliyunPnvsClient;

    @Value("${aliyun.pnvs.sign-name}")
    private String signName;

    @Value("${aliyun.pnvs.template-code}")
    private String templateCode;

    @Value("${aliyun.pnvs.template-param}")
    private String templateParam;

    @Override
    public void sendVerifyCode(PhoneNumber phoneNumber) {
        try {
            SendSmsVerifyCodeRequest request = new SendSmsVerifyCodeRequest();
            request.setPhoneNumber(phoneNumber.getValue());
            request.setSignName(signName);
            request.setTemplateCode(templateCode);
            request.setTemplateParam(templateParam);
            SendSmsVerifyCodeResponse response = aliyunPnvsClient.sendSmsVerifyCodeWithOptions(request, new RuntimeOptions());
            SendSmsVerifyCodeResponseBody body = response == null ? null : response.getBody();
            if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
                log.warn("event=auth.sms.send.rejected code={} providerRequestId={}",
                        body == null ? null : body.getCode(),
                        body == null ? null : body.getRequestId());
                throw new AppException(
                        ResponseCode.VERIFY_CODE_SEND_ERROR.getCode(),
                        ResponseCode.VERIFY_CODE_SEND_ERROR.getInfo(),
                        ResponseCode.VERIFY_CODE_SEND_ERROR.getCategory());
            }
            log.info("event=auth.sms.send.accepted providerRequestId={}", body.getRequestId());
        } catch (AppException e) {
            throw e;
        } catch (TeaException e) {
            // SDK 异常文本可能包含手机号和请求参数，不将原文写入日志。
            log.warn("event=auth.sms.send.failed exceptionType={}", e.getClass().getSimpleName());
            throw new AppException(
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getCode(),
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getInfo(),
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getCategory());
        } catch (Exception e) {
            log.error("event=auth.sms.send.error exceptionType={}", e.getClass().getSimpleName());
            throw new AppException(
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getCode(),
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getInfo(),
                    ResponseCode.VERIFY_CODE_SEND_ERROR.getCategory());
        }
    }

    @Override
    public boolean checkVerifyCode(PhoneNumber phoneNumber, String code) {
        try {
            CheckSmsVerifyCodeRequest request = new CheckSmsVerifyCodeRequest();
            request.setPhoneNumber(phoneNumber.getValue());
            request.setVerifyCode(code);
            CheckSmsVerifyCodeResponse response = aliyunPnvsClient.checkSmsVerifyCodeWithOptions(request, new RuntimeOptions());
            CheckSmsVerifyCodeResponseBody body = response == null ? null : response.getBody();
            // Success 只表示 API 调用成功；只有 Model.VerifyResult=PASS 才表示验证码匹配。
            // 缺少明确核验结果时拒绝登录，不把未知/不完整响应当作验证通过。
            return body != null
                    && Boolean.TRUE.equals(body.getSuccess())
                    && body.getModel() != null
                    && "PASS".equals(body.getModel().getVerifyResult());
        } catch (TeaException e) {
            log.warn("event=auth.sms.check.failed exceptionType={}", e.getClass().getSimpleName());
            return false;
        } catch (Exception e) {
            log.error("event=auth.sms.check.error exceptionType={}", e.getClass().getSimpleName());
            return false;
        }
    }
}
