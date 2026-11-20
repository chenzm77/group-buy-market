package com.github.chenzm77.user.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateAddressRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 要修改的地址 ID；操作人的 userId 从可信 RPC 上下文获取。 */
    private Long addressId;
    private String receiverName;
    private String receiverPhone;
    private String province;
    private String city;
    private String district;
    private String detailAddress;
}
