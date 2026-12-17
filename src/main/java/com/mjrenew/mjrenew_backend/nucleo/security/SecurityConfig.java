package com.mjrenew.mjrenew_backend.nucleo.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import com.mjrenew.mjrenew_backend.nucleo.usuario.repository.UsuarioRepository;

/**
 * Las vistas y recursos estáticos son públicos. La API exige autenticación,
 * salvo las rutas de entrada y el catálogo público. Los endpoints de cada rol
 * aplican además @PreAuthorize. Las escrituras desde el navegador usan un token
 * CSRF de la sesión; el webhook de Stripe se valida con su propia firma.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] RUTAS_PUBLICAS_VISTAS = {
            "/", "/login", "/registro", "/verificar-correo", "/catalogo", "/pieza",
            "/recuperar-contrasena", "/restablecer-contrasena",
            "/comprador", "/propietario", "/restaurador",
            "/transportista", "/administrador", "/perfil-restaurador",
            "/css/**", "/js/**"
    };

    private static final String[] RUTAS_PUBLICAS_API = {
            "/api/auth/csrf", "/api/auth/registrarUsuario", "/api/auth/iniciarSesion",
            "/api/auth/verificarCorreo", "/api/auth/reenviarVerificacionCorreo",
            "/api/auth/solicitarRecuperacionContrasena", "/api/auth/restablecerContrasena",
            "/api/catalogo/explorarCatalogo", "/api/catalogo/obtenerDetallePiezaCatalogo/**",
            "/api/restaurador/obtenerPerfilPublico/**", "/webhook/stripe"
    };

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    /**
     * Repositorio explícito de sesión: AuthService autentica manualmente dentro de
     * un @RestController (no a través de un filtro de login), así que debe guardar
     * el SecurityContext aquí mismo para que las siguientes peticiones reconozcan
     * al usuario. Sin este paso el login respondería 200 pero la sesión no persistiría.
     */
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository securityContextRepository,
                                                   UsuarioRepository usuarios) throws Exception {
        http
                .csrf(csrf ->
                        csrf.ignoringRequestMatchers(
                                "/webhook/stripe"
                        )
                )
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .addFilterAfter(new SesionCredencialesFilter(usuarios), SecurityContextHolderFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(RUTAS_PUBLICAS_VISTAS).permitAll()
                        .requestMatchers(RUTAS_PUBLICAS_API).permitAll()
                        // También rechaza sesiones creadas antes de habilitar RF-002.
                        .requestMatchers("/api/**").access((authentication, request) -> {
                            var actual = authentication.get();
                            return new AuthorizationDecision(actual != null && actual.isAuthenticated()
                                    && actual.getPrincipal() instanceof UsuarioPrincipal principal
                                    && Boolean.TRUE.equals(principal.getUsuario().getActivoUsuario())
                                    && Boolean.TRUE.equals(principal.getUsuario().getCorreoVerificadoUsuario()));
                        })
                        .anyRequest().permitAll()
                )
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                        (request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "No autenticado")
                ));

        return http.build();
    }
}
