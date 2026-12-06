package space.cosmocats.marketplace.common.config.security;

import java.util.Set;
import java.util.HashSet;
import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;

public class GithubAuthoritiesMapper implements GrantedAuthoritiesMapper {

    private static final GrantedAuthority USER = new SimpleGrantedAuthority("ROLE_USER");

    @Override
    public Collection<? extends GrantedAuthority> mapAuthorities(Collection<? extends GrantedAuthority> authorities) {
        Set<GrantedAuthority> mapped = new HashSet<>();
        for (GrantedAuthority authority : authorities) {
            String name = authority.getAuthority();
            if (name == null || !name.startsWith("ROLE_")) {
                mapped.add(authority);
            }
        }
        mapped.add(USER);
        return Set.copyOf(mapped);
    }

}
