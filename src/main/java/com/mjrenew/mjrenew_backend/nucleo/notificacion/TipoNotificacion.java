package com.mjrenew.mjrenew_backend.nucleo.notificacion;

public enum TipoNotificacion {
    ANTIGUEDAD_ASIGNADA("Nueva antigüedad asignada", "Tienes una antigüedad asignada para evaluar."),
    PRESUPUESTO_PRESENTADO("Presupuesto disponible", "Tu restaurador presentó el presupuesto de tu antigüedad."),
    AVANCE_PUBLICADO("Nuevo avance de restauración", "Tu restaurador publicó un avance con evidencia fotográfica."),
    RESTAURACION_TERMINADA("Restauración terminada", "Tu antigüedad está restaurada. Revisa las fotografías finales y coordina su entrega."),
    PAGO_RESTAURACION_CONFIRMADO_PROPIETARIO("Pago de restauración confirmado",
            "Tu pago de restauración fue confirmado. El dinero permanece retenido hasta la confirmación de entrega."),
    PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR("Pago de restauración confirmado",
            "El propietario completó el pago de esta restauración. El dinero permanece retenido hasta la confirmación de entrega."),
    PAGO_COMPRADOR_CONFIRMADO("Pago de comprador confirmado",
            "El pago de la compra de tu antigüedad fue confirmado. La transferencia del dinero a tu cuenta se procesa por separado."),
    ANTIGUEDAD_PUBLICADA_CATALOGO("Antigüedad publicada en catálogo",
            "Tu antigüedad ya está publicada y disponible para compra en el catálogo de MJ Renew."),
    PAGO_LIBERADO_RESTAURADOR("Pago de restauración liberado",
            "El pago de tu restauración fue transferido a tu cuenta conectada de Stripe."),
    RECORDATORIO_RECOLECCION_PROPIETARIO("Recordatorio de recolección", "La recolección de tu antigüedad está programada."),
    RECORDATORIO_RECOLECCION_TRANSPORTISTA("Recordatorio de recolección", "Tienes una recolección asignada y programada."),
    RECORDATORIO_ENTREGA_PROPIETARIO("Recordatorio de entrega", "La entrega de tu antigüedad restaurada está programada."),
    RECORDATORIO_ENTREGA_COMPRADOR("Recordatorio de entrega", "La entrega de la antigüedad que compraste está programada."),
    RECORDATORIO_ENTREGA_TRANSPORTISTA("Recordatorio de entrega", "Tienes una entrega asignada y programada."),
    CATALOGO_PROXIMO_A_EXPIRAR("Tu publicación está próxima a vencer",
            "La publicación de tu antigüedad en el catálogo está próxima a vencer.");

    private final String titulo;
    private final String mensaje;
    TipoNotificacion(String titulo, String mensaje) { this.titulo = titulo; this.mensaje = mensaje; }
    public String titulo() { return titulo; }
    public String mensaje() { return mensaje; }
    public String rutaPanel() {
        return switch (this) {
            case ANTIGUEDAD_ASIGNADA, PAGO_RESTAURACION_CONFIRMADO_RESTAURADOR, PAGO_LIBERADO_RESTAURADOR -> "/restaurador";
            case RECORDATORIO_RECOLECCION_TRANSPORTISTA, RECORDATORIO_ENTREGA_TRANSPORTISTA -> "/transportista";
            case RECORDATORIO_ENTREGA_COMPRADOR -> "/comprador";
            default -> "/propietario";
        };
    }
}
