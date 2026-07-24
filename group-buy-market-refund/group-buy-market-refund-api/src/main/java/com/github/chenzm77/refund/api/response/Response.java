package com.github.chenzm77.refund.api.response;

import com.github.chenzm77.refund.types.enums.ResponseCode;
import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Response<T> implements Serializable {
    private String code;
    private String msg;
    private T data;

    public static <T> Response<T> success(T data) { return Response.<T>builder().code(ResponseCode.SUCCESS.getCode()).msg(ResponseCode.SUCCESS.getInfo()).data(data).build(); }
    public static <T> Response<T> fail(String code, String msg) { return Response.<T>builder().code(code).msg(msg).build(); }
}
