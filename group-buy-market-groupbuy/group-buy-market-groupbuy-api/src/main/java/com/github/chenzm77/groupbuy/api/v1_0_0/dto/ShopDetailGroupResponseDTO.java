package com.github.chenzm77.groupbuy.api.v1_0_0.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable; import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopDetailGroupResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
    private List<TeamDTO> topWaitingTeams;
}