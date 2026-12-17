package com.mjrenew.mjrenew_backend.nucleo.antiguedad.entity;

import com.mjrenew.mjrenew_backend.nucleo.enums.EstadoAntiguedad;
import com.mjrenew.mjrenew_backend.nucleo.enums.EstiloMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.MaterialMueble;
import com.mjrenew.mjrenew_backend.nucleo.enums.TipoMueble;
import com.mjrenew.mjrenew_backend.nucleo.usuario.entity.Usuario;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.math.BigDecimal;

@Entity
@Table(name = "antiguedades")
public class Antiguedad {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "antiguedades_id")
    private UUID antiguedadesId;

    @ManyToOne
    @JoinColumn(name = "propietario_id", nullable = false)
    private Usuario propietario;

    @ManyToOne
    @JoinColumn(name = "restaurador_id")
    private Usuario restaurador;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_mueble", nullable = false)
    private TipoMueble tipoMueble;

    @Enumerated(EnumType.STRING)
    @Column(name = "estilo_mueble")
    private EstiloMueble estiloMueble;

    @Enumerated(EnumType.STRING)
    @Column(name = "material_mueble")
    private MaterialMueble materialMueble;

    @Column(name = "descripcion_danios_antiguedad")
    private String descripcionDaniosAntiguedad;

    @Column(name = "procedencia_mueble", length = 300)
    private String procedenciaMueble;

    @Column(name = "material_otro", length = 150) private String materialOtro;
    @Column(name = "estilo_otro", length = 150) private String estiloOtro;
    @Column(name = "direccion_ubicacion", length = 300) private String direccionUbicacion;
    @Column(name = "direccion_validada", length = 500) private String direccionValidada;
    @Column(name = "ciudad_ubicacion", length = 100) private String ciudadUbicacion;
    @Column(name = "estado_ubicacion", length = 100) private String estadoUbicacion;
    @Column(name = "latitud_ubicacion", precision = 9, scale = 6) private BigDecimal latitudUbicacion;
    @Column(name = "longitud_ubicacion", precision = 9, scale = 6) private BigDecimal longitudUbicacion;
    @Column(name = "geocodificada_en") private OffsetDateTime geocodificadaEn;
    @Column(name = "fuente_geocodificacion", length = 200) private String fuenteGeocodificacion;
    @Column(name = "solicitud_captura_id") private UUID solicitudCapturaId;
    @Column(name = "huella_captura", length = 64) private String huellaCaptura;

    public String getMaterialOtro() { return materialOtro; }
    public void setMaterialOtro(String valor) { materialOtro = valor; }
    public String getEstiloOtro() { return estiloOtro; }
    public void setEstiloOtro(String valor) { estiloOtro = valor; }
    public String getDireccionUbicacion() { return direccionUbicacion; }
    public void setDireccionUbicacion(String valor) { direccionUbicacion = valor; }
    public String getDireccionValidada() { return direccionValidada; }
    public void setDireccionValidada(String valor) { direccionValidada = valor; }
    public String getCiudadUbicacion() { return ciudadUbicacion; }
    public void setCiudadUbicacion(String valor) { ciudadUbicacion = valor; }
    public String getEstadoUbicacion() { return estadoUbicacion; }
    public void setEstadoUbicacion(String valor) { estadoUbicacion = valor; }
    public BigDecimal getLatitudUbicacion() { return latitudUbicacion; }
    public void setLatitudUbicacion(BigDecimal valor) { latitudUbicacion = valor; }
    public BigDecimal getLongitudUbicacion() { return longitudUbicacion; }
    public void setLongitudUbicacion(BigDecimal valor) { longitudUbicacion = valor; }
    public OffsetDateTime getGeocodificadaEn() { return geocodificadaEn; }
    public void setGeocodificadaEn(OffsetDateTime valor) { geocodificadaEn = valor; }
    public String getFuenteGeocodificacion() { return fuenteGeocodificacion; }
    public void setFuenteGeocodificacion(String valor) { fuenteGeocodificacion = valor; }
    public UUID getSolicitudCapturaId() { return solicitudCapturaId; }
    public void setSolicitudCapturaId(UUID valor) { solicitudCapturaId = valor; }
    public String getHuellaCaptura() { return huellaCaptura; }
    public void setHuellaCaptura(String valor) { huellaCaptura = valor; }

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_actual_antiguedad", nullable = false)
    private EstadoAntiguedad estadoActualAntiguedad;

    @Column(name = "registrada_en_antiguedad", nullable = false)
    private OffsetDateTime registradaEnAntiguedad;

    @Column(name = "restauracion_inicio_antiguedad")
    private OffsetDateTime restauracionInicioAntiguedad;

    @Column(name = "restauracion_fin_antiguedad")
    private OffsetDateTime restauracionFinAntiguedad;

    @Column(name = "motivo_rechazo_evaluacion")
    private String motivoRechazoEvaluacion;

    public UUID getAntiguedadesId() {
        return antiguedadesId;
    }

    public void setAntiguedadesId(UUID antiguedadesId) {
        this.antiguedadesId = antiguedadesId;
    }

    public Usuario getPropietario() {
        return propietario;
    }

    public void setPropietario(Usuario propietario) {
        this.propietario = propietario;
    }

    public Usuario getRestaurador() {
        return restaurador;
    }

    public void setRestaurador(Usuario restaurador) {
        this.restaurador = restaurador;
    }

    public TipoMueble getTipoMueble() {
        return tipoMueble;
    }

    public void setTipoMueble(TipoMueble tipoMueble) {
        this.tipoMueble = tipoMueble;
    }

    public EstiloMueble getEstiloMueble() {
        return estiloMueble;
    }

    public void setEstiloMueble(EstiloMueble estiloMueble) {
        this.estiloMueble = estiloMueble;
    }

    public MaterialMueble getMaterialMueble() {
        return materialMueble;
    }

    public void setMaterialMueble(MaterialMueble materialMueble) {
        this.materialMueble = materialMueble;
    }

    public String getDescripcionDaniosAntiguedad() {
        return descripcionDaniosAntiguedad;
    }

    public void setDescripcionDaniosAntiguedad(String descripcionDaniosAntiguedad) {
        this.descripcionDaniosAntiguedad = descripcionDaniosAntiguedad;
    }

    public String getProcedenciaMueble() {
        return procedenciaMueble;
    }

    public void setProcedenciaMueble(String procedenciaMueble) {
        this.procedenciaMueble = procedenciaMueble;
    }

    public EstadoAntiguedad getEstadoActualAntiguedad() {
        return estadoActualAntiguedad;
    }

    public void setEstadoActualAntiguedad(EstadoAntiguedad estadoActualAntiguedad) {
        this.estadoActualAntiguedad = estadoActualAntiguedad;
    }

    public OffsetDateTime getRegistradaEnAntiguedad() {
        return registradaEnAntiguedad;
    }

    public void setRegistradaEnAntiguedad(OffsetDateTime registradaEnAntiguedad) {
        this.registradaEnAntiguedad = registradaEnAntiguedad;
    }

    public OffsetDateTime getRestauracionInicioAntiguedad() {
        return restauracionInicioAntiguedad;
    }

    public void setRestauracionInicioAntiguedad(OffsetDateTime restauracionInicioAntiguedad) {
        this.restauracionInicioAntiguedad = restauracionInicioAntiguedad;
    }

    public OffsetDateTime getRestauracionFinAntiguedad() {
        return restauracionFinAntiguedad;
    }

    public void setRestauracionFinAntiguedad(OffsetDateTime restauracionFinAntiguedad) {
        this.restauracionFinAntiguedad = restauracionFinAntiguedad;
    }

    public String getMotivoRechazoEvaluacion() {
        return motivoRechazoEvaluacion;
    }

    public void setMotivoRechazoEvaluacion(String motivoRechazoEvaluacion) {
        this.motivoRechazoEvaluacion = motivoRechazoEvaluacion;
    }
}
