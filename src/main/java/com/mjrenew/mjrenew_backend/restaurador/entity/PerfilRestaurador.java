package com.mjrenew.mjrenew_backend.restaurador.entity;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.mjrenew.mjrenew_backend.nucleo.enums.DisponibilidadRestaurador;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.BatchSize;

@Entity
@Table(name = "perfiles_restaurador")
public class PerfilRestaurador {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "perfiles_restaurador_id")
    private UUID perfilesRestauradorId;

    @OneToOne
    @JoinColumn(name = "restaurador_id", nullable = false, unique = true)
    private Usuario restaurador;

    @Column(name = "nombre_publico_restaurador", length = 100)
    private String nombrePublico;

    @Column(name = "ciudad_restaurador", length = 100)
    private String ciudad;

    @Version
    @Column(name = "version_perfil", nullable = false)
    private Long version = 0L;

    @OneToMany(mappedBy = "perfil", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orden ASC, fotografiaId ASC")
    @BatchSize(size = 50)
    private List<FotografiaPortafolio> portafolio = new ArrayList<>();

    public String getNombrePublico() { return nombrePublico; }
    public void setNombrePublico(String nombrePublico) { this.nombrePublico = nombrePublico; }
    public String getCiudad() { return ciudad; }
    public void setCiudad(String ciudad) { this.ciudad = ciudad; }
    public Long getVersion() { return version; }
    public List<FotografiaPortafolio> getPortafolio() { return portafolio; }
    public boolean tieneDatosPublicosCompletos() {
        return nombrePublico != null && !nombrePublico.isBlank() && ciudad != null && !ciudad.isBlank();
    }

    @Column(name = "especialidad_restaurador", length = 150, nullable = false)
    private String especialidadRestaurador;

    @Column(name = "anos_experiencia_restaurador", nullable = false)
    private Short anosExperienciaRestaurador;

    @Column(name = "descripcion_bio_restaurador")
    private String descripcionBioRestaurador;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "disponibilidad_restaurador", nullable = false, columnDefinition = "disponibilidad_restaurador")
    private DisponibilidadRestaurador disponibilidadRestaurador;

    @Column(name = "aprobado_por_admin_restaurador", nullable = false)
    private Boolean aprobadoPorAdminRestaurador;

    @Column(name = "actualizado_en_restaurador", nullable = false)
    private OffsetDateTime actualizadoEnRestaurador;

    public UUID getPerfilesRestauradorId() {
        return perfilesRestauradorId;
    }

    public void setPerfilesRestauradorId(UUID perfilesRestauradorId) {
        this.perfilesRestauradorId = perfilesRestauradorId;
    }

    public Usuario getRestaurador() {
        return restaurador;
    }

    public void setRestaurador(Usuario restaurador) {
        this.restaurador = restaurador;
    }

    public String getEspecialidadRestaurador() {
        return especialidadRestaurador;
    }

    public void setEspecialidadRestaurador(String especialidadRestaurador) {
        this.especialidadRestaurador = especialidadRestaurador;
    }

    public Short getAnosExperienciaRestaurador() {
        return anosExperienciaRestaurador;
    }

    public void setAnosExperienciaRestaurador(Short anosExperienciaRestaurador) {
        this.anosExperienciaRestaurador = anosExperienciaRestaurador;
    }

    public String getDescripcionBioRestaurador() {
        return descripcionBioRestaurador;
    }

    public void setDescripcionBioRestaurador(String descripcionBioRestaurador) {
        this.descripcionBioRestaurador = descripcionBioRestaurador;
    }

    public DisponibilidadRestaurador getDisponibilidadRestaurador() {
        return disponibilidadRestaurador;
    }

    public void setDisponibilidadRestaurador(DisponibilidadRestaurador disponibilidadRestaurador) {
        this.disponibilidadRestaurador = disponibilidadRestaurador;
    }

    public Boolean getAprobadoPorAdminRestaurador() {
        return aprobadoPorAdminRestaurador;
    }

    public void setAprobadoPorAdminRestaurador(Boolean aprobadoPorAdminRestaurador) {
        this.aprobadoPorAdminRestaurador = aprobadoPorAdminRestaurador;
    }

    public OffsetDateTime getActualizadoEnRestaurador() {
        return actualizadoEnRestaurador;
    }

    public void setActualizadoEnRestaurador(OffsetDateTime actualizadoEnRestaurador) {
        this.actualizadoEnRestaurador = actualizadoEnRestaurador;
    }
}
