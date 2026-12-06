package space.cosmocats.marketplace.auth.web.dto;

import lombok.Builder;

@Builder
public record ProfileResponse(
        String id,
        String login
) {}
