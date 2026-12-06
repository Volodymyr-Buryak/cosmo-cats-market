package space.cosmocats.marketplace.auth.web.dto;

import lombok.Builder;

@Builder
public record CsrfResponse(
        String headerName,
        String parameterName,
        String token
) {}
