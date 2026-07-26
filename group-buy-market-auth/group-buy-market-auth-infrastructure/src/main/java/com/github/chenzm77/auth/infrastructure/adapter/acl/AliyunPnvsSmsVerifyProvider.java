package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.aliyun.dypnsapi20170525.Client;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponse;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeResponse;
import com.aliyun.tea.TeaException;
import com.aliyun.teautil.models.RuntimeOptions;
import com.github.chenzm77.auth.domain.session.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.domain.session.model.vo.PhoneNumber;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.auth.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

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
            log.info("PNVS send success, phone={}, requestId={}", phoneNumber.getValue(), response.getBody().getRequestId());
        } catch (TeaException e) {
            log.warn("PNVS send business failed, phone={}, message={}", phoneNumber.getValue(), e.getMessage(), e);
            throw new AppException(ResponseCode.VERIFY_CODE_SEND_ERROR);
        } catch (Exception e) {
            log.error("PNVS send system failed, phone={}", phoneNumber.getValue(), e);
            throw new AppException(ResponseCode.VERIFY_CODE_SEND_ERROR);
        }
    }

    @Override
    public boolean checkVerifyCode(PhoneNumber phoneNumber, String code) {
        try {
            CheckSmsVerifyCodeRequest request = new CheckSmsVerifyCodeRequest();
            request.setPhoneNumber(phoneNumber.getValue());
            request.setVerifyCode(code);
            CheckSmsVerifyCodeResponse response = aliyunPnvsClient.checkSmsVerifyCodeWithOptions(request, new RuntimeOptions());
            return Boolean.TRUE.equals(response.getBody().getSuccess());
        } catch (TeaException e) {
            log.warn("PNVS check business failed, phone={}, message={}", phoneNumber.getValue(), e.getMessage(), e);
            return false;
        } catch (Exception e) {
            log.error("PNVS check system failed, phone={}", phoneNumber.getValue(), e);
            return false;
        }
    }
}
