package com.mjrenew.mjrenew_backend.catalogo.repository;

import com.mjrenew.mjrenew_backend.catalogo.dto.CatalogoFiltrosRequest;
import com.mjrenew.mjrenew_backend.catalogo.entity.CatalogoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoMueble;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.util.*;

public final class CatalogoSpecifications {
    private CatalogoSpecifications() {}
    public static Specification<CatalogoAntiguedad> filtrar(CatalogoFiltrosRequest filtros, OffsetDateTime ahora) {
        return (root, query, cb) -> {
            var condiciones = new ArrayList<Predicate>();
            condiciones.add(cb.isTrue(root.get("activaCatalogo")));
            condiciones.add(cb.greaterThan(root.get("expiraEnCatalogo"), ahora));
            var antiguedad = root.join("antiguedad");
            if (filtros.tipos() != null && !filtros.tipos().isEmpty()) condiciones.add(antiguedad.get("tipoMueble").in(filtros.tipos()));
            if (filtros.material() != null) condiciones.add(cb.equal(antiguedad.get("materialMueble"), filtros.material()));
            if (filtros.estilo() != null) condiciones.add(cb.equal(antiguedad.get("estiloMueble"), filtros.estilo()));
            if (filtros.precioMin() != null) condiciones.add(cb.greaterThanOrEqualTo(root.get("precioMxnCatalogo"), filtros.precioMin()));
            if (filtros.precioMax() != null) condiciones.add(cb.lessThanOrEqualTo(root.get("precioMxnCatalogo"), filtros.precioMax()));
            if (filtros.busqueda() != null && !filtros.busqueda().isBlank()) {
                var texto = Normalizer.normalize(filtros.busqueda().trim(), Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT).replace(' ', '_');
                var tipos = Arrays.stream(TipoMueble.values()).filter(t -> t.name().contains(texto)).toList();
                condiciones.add(tipos.isEmpty() ? cb.disjunction() : antiguedad.get("tipoMueble").in(tipos));
            }
            return cb.and(condiciones.toArray(Predicate[]::new));
        };
    }
}
