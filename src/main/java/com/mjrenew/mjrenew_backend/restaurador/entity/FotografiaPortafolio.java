package com.mjrenew.mjrenew_backend.restaurador.entity;

import jakarta.persistence.*;
import java.util.UUID;

/** Trabajos del perfil profesional; no son evidencias de una antigüedad (RF-026). */
@Entity
@Table(name = "portafolio_restaurador")
public class FotografiaPortafolio {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "fotografia_id")
    private UUID fotografiaId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "perfil_id", nullable = false)
    private PerfilRestaurador perfil;
    @Column(nullable = false, length = 1000, unique = true)
    private String url;
    @Column(nullable = false)
    private Integer orden;
    public UUID getFotografiaId() { return fotografiaId; }
    public PerfilRestaurador getPerfil() { return perfil; }
    public void setPerfil(PerfilRestaurador perfil) { this.perfil = perfil; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public Integer getOrden() { return orden; }
    public void setOrden(Integer orden) { this.orden = orden; }
}
