package com.github.chenzm77.groupbuy.api.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OccupyTeamSeatResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private String requestId;
    private Long teamId;
    private Long teamMemberId;
    private String role;
    private Boolean success;
}
