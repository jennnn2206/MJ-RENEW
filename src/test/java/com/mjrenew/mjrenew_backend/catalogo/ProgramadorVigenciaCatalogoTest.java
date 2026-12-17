package com.mjrenew.mjrenew_backend.catalogo;

import com.mjrenew.mjrenew_backend.catalogo.service.ProgramadorVigenciaCatalogo;
import com.mjrenew.mjrenew_backend.catalogo.service.VigenciaCatalogoService;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.mockito.Mockito.*;

class ProgramadorVigenciaCatalogoTest {
    @Test
    void unFalloNoDetieneElLoteYSePuedeReintentar() {
        var vigencia = mock(VigenciaCatalogoService.class);
        var primero = UUID.randomUUID(); var segundo = UUID.randomUUID();
        when(vigencia.buscarVencidas()).thenReturn(List.of(primero, segundo)).thenReturn(List.of(primero));
        doThrow(new IllegalStateException("Fallo temporal simulado")).doNothing().when(vigencia).desactivar(primero);
        var programador = new ProgramadorVigenciaCatalogo(vigencia);
        programador.revisarVencidas(); programador.revisarVencidas();
        verify(vigencia, times(2)).desactivar(primero);
        verify(vigencia).desactivar(segundo);
    }
}
