package com.github.chenzm77.user.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

/** 当前用户的地址操作；userId 仍由可信 RPC 上下文提供。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AddressIdRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long addressId;
}
