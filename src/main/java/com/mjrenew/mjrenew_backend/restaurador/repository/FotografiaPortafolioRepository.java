package com.mjrenew.mjrenew_backend.restaurador.repository;
import com.mjrenew.mjrenew_backend.restaurador.entity.FotografiaPortafolio;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface FotografiaPortafolioRepository extends JpaRepository<FotografiaPortafolio, UUID> {
    boolean existsByUrl(String url);
}
