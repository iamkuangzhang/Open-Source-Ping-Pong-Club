package org.opensourcepingpong.common.security;

import jakarta.servlet.*; import jakarta.servlet.http.*;
import org.opensourcepingpong.auth.*;
import org.opensourcepingpong.user.domain.UserRepository;
import org.opensourcepingpong.user.domain.UserStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;
    public JwtAuthenticationFilter(JwtService jwt, UserRepository users){this.jwt=jwt;this.users=users;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,java.io.IOException {
        String h=request.getHeader("Authorization");
        if(h!=null&&h.startsWith("Bearer "))jwt.parseAccess(h.substring(7))
            .filter(p -> users.existsByIdAndStatusAndCredentialVersion(p.userId(), UserStatus.NORMAL, p.credentialVersion()))
            .ifPresent(p->SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p,null,java.util.List.of())));
        chain.doFilter(request,response);
    }
}
