package com.devcool.adapters.in.web.dto.mapper;

import com.devcool.adapters.in.web.dto.response.PresenceResponse;
import com.devcool.domain.presence.model.UserPresence;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface PresenceDtoMapper {

  PresenceResponse toResponse(UserPresence presence);

  List<PresenceResponse> toResponses(List<UserPresence> presences);
}
