package com.mjrenew.mjrenew_backend.restaurador.repository;

import com.mjrenew.mjrenew_backend.nucleo.enums.DisponibilidadRestaurador;
import com.mjrenew.mjrenew_backend.restaurador.dto.RestauradorFiltrosRequest;
import com.mjrenew.mjrenew_backend.restaurador.entity.PerfilRestaurador;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;

public final class PerfilRestauradorSpecifications {
    private static final String ACENTOS = "áàäâãåéèëêíìïîóòöôõúùüûñç";

    private PerfilRestauradorSpecifications() {}

    public static Specification<PerfilRestaurador> disponibles(RestauradorFiltrosRequest filtros) {
        return (root, query, cb) -> {
            var condiciones = new ArrayList<Predicate>();
            condiciones.add(cb.equal(root.get("disponibilidadRestaurador"), DisponibilidadRestaurador.DISPONIBLE));
            condiciones.add(cb.isTrue(root.get("aprobadoPorAdminRestaurador")));
            condiciones.add(cb.isTrue(root.join("restaurador").get("activoUsuario")));
            condiciones.add(cb.isNotNull(root.get("nombrePublico")));
            condiciones.add(cb.notEqual(cb.trim(root.get("nombrePublico")), ""));
            condiciones.add(cb.isNotNull(root.get("ciudad")));
            condiciones.add(cb.notEqual(cb.trim(root.get("ciudad")), ""));
            if (filtros.ciudad() != null && !filtros.ciudad().isBlank()) {
                condiciones.add(cb.equal(cb.function("translate", String.class, cb.lower(cb.trim(root.get("ciudad"))),
                        cb.literal(ACENTOS), cb.literal(normalizar(ACENTOS))), normalizar(filtros.ciudad().strip())));
            }
            if (filtros.especialidad() != null && !filtros.especialidad().isBlank()) {
                String texto = normalizar(filtros.especialidad().strip())
                        .replace("!", "!!").replace("%", "!%").replace("_", "!_");
                var especialidad = cb.function("translate", String.class,
                        cb.lower(root.get("especialidadRestaurador")), cb.literal(ACENTOS), cb.literal(normalizar(ACENTOS)));
                condiciones.add(cb.like(especialidad, "%" + texto + "%", '!'));
            }
            return cb.and(condiciones.toArray(Predicate[]::new));
        };
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
