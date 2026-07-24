package com.github.chenzm77.payment.trigger.http;

import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/payment/notify")
public class PaymentNotifyController {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @PostMapping("/alipay")
    public String alipayNotify(HttpServletRequest request) {
        Map<String, String[]> parameterMap = request.getParameterMap();
        Map<String, String> params = new HashMap<>();
        parameterMap.forEach((k, v) -> params.put(k, v != null && v.length > 0 ? v[0] : null));
        return paymentApplicationService.handleAlipayNotify(params);
    }
}
