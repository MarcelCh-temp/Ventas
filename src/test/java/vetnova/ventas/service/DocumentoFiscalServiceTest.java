package vetnova.ventas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vetnova.ventas.client.AuthClient;
import vetnova.ventas.client.dto.UsuarioDTO;
import vetnova.ventas.dto.DocumentoFiscalResponse;
import vetnova.ventas.dto.EmitirFacturaRequest;
import vetnova.ventas.exception.ResourceNotFoundException;
import vetnova.ventas.model.*;
import vetnova.ventas.repository.DocumentoFiscalRepository;
import vetnova.ventas.repository.VentaRepository;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("DocumentoFiscalService - pruebas unitarias con 100% de cobertura")
class DocumentoFiscalServiceTest {

    @Mock private VentaRepository ventaRepo;
    @Mock private DocumentoFiscalRepository docRepo;
    @Mock private AuthClient authClient;

    @InjectMocks private DocumentoFiscalService documentoFiscalService;

    private Venta ventaConCliente;
    private Venta ventaSinCliente;

    @BeforeEach
    void setUp() {
        ventaConCliente = Venta.builder().id(100L).clienteId(50L)
                .tipoVenta(TipoVenta.SUCURSAL).estado(EstadoVenta.PAGADA)
                .subtotal(new BigDecimal("11900")).descuento(BigDecimal.ZERO).total(new BigDecimal("11900")).build();

        ventaSinCliente = Venta.builder().id(200L).clienteId(null)  // sin cliente identificado
                .tipoVenta(TipoVenta.SUCURSAL).estado(EstadoVenta.PAGADA)
                .subtotal(new BigDecimal("5950")).descuento(BigDecimal.ZERO).total(new BigDecimal("5950")).build();
    }

    @Nested @DisplayName("emitirBoleta()")
    class EmitirBoleta {

        @Test @DisplayName("Emite boleta consultando el RUT a Autenticación")
        void emiteBoletaConClienteIdentificado() {
            UsuarioDTO cliente = new UsuarioDTO(50L, "Carla", "Soto", "carla@v.cl", "11111111-1");
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaConCliente));
            when(docRepo.existsByVentaId(100L)).thenReturn(false);
            when(authClient.obtenerUsuarioPorId(50L)).thenReturn(cliente);
            when(docRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            DocumentoFiscalResponse resp = documentoFiscalService.emitirBoleta(100L);

            assertThat(resp.getTipoDocumento()).isEqualTo(TipoDocumento.BOLETA);
            assertThat(resp.getRutCliente()).isEqualTo("11111111-1");
            assertThat(resp.getTotalNeto()).isEqualByComparingTo("10000");
            assertThat(resp.getIva()).isEqualByComparingTo("1900");
            assertThat(resp.getNumeroDocumento()).isEqualTo("BOL-00000100");
        }

        @Test @DisplayName("Emite boleta sin RUT cuando la venta no tiene cliente asociado")
        void emiteBoletaSinCliente() {
            // clienteId == null → NO debe llamar a authClient → rutCliente queda null
            when(ventaRepo.findById(200L)).thenReturn(Optional.of(ventaSinCliente));
            when(docRepo.existsByVentaId(200L)).thenReturn(false);
            when(docRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            DocumentoFiscalResponse resp = documentoFiscalService.emitirBoleta(200L);

            assertThat(resp.getRutCliente()).isNull();
            verify(authClient, never()).obtenerUsuarioPorId(any());
        }

        @Test @DisplayName("Lanza excepción si la venta no existe")
        void ventaNoExiste() {
            when(ventaRepo.findById(999L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> documentoFiscalService.emitirBoleta(999L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test @DisplayName("Lanza excepción si ya existe documento para esa venta")
        void documentoDuplicado() {
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaConCliente));
            when(docRepo.existsByVentaId(100L)).thenReturn(true);
            assertThatThrownBy(() -> documentoFiscalService.emitirBoleta(100L))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(docRepo, never()).save(any());
        }
    }

    @Nested @DisplayName("emitirFactura()")
    class EmitirFactura {

        @Test @DisplayName("Emite factura con RUT de empresa proporcionado (no consulta Auth)")
        void emiteFacturaConRutEmpresa() {
            EmitirFacturaRequest req = new EmitirFacturaRequest("VetMed SpA", "77888999-2");
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaConCliente));
            when(docRepo.existsByVentaId(100L)).thenReturn(false);
            when(docRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            DocumentoFiscalResponse resp = documentoFiscalService.emitirFactura(100L, req);

            assertThat(resp.getTipoDocumento()).isEqualTo(TipoDocumento.FACTURA);
            assertThat(resp.getRutCliente()).isEqualTo("77888999-2");
            assertThat(resp.getRazonSocial()).isEqualTo("VetMed SpA");
            assertThat(resp.getNumeroDocumento()).isEqualTo("FAC-00000100");
            verify(authClient, never()).obtenerUsuarioPorId(any());
        }

        @Test @DisplayName("Emite factura consultando RUT a Auth cuando rutEmpresa es null")
        void emiteFacturaConsultandoRutAAuth() {
            // rutEmpresa null → rutManual null → entra al if → llama a authClient
            EmitirFacturaRequest req = new EmitirFacturaRequest("VetMed SpA", null);
            UsuarioDTO cliente = new UsuarioDTO(50L, "Carla", "Soto", "c@v.cl", "11111111-1");
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaConCliente));
            when(docRepo.existsByVentaId(100L)).thenReturn(false);
            when(authClient.obtenerUsuarioPorId(50L)).thenReturn(cliente);
            when(docRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            DocumentoFiscalResponse resp = documentoFiscalService.emitirFactura(100L, req);

            assertThat(resp.getRutCliente()).isEqualTo("11111111-1");
            verify(authClient).obtenerUsuarioPorId(50L);
        }
    }

    @Nested @DisplayName("obtenerPorVenta()")
    class ObtenerPorVenta {

        @Test @DisplayName("Retorna el documento existente de una venta")
        void documentoExiste() {
            DocumentoFiscal doc = DocumentoFiscal.builder().id(1L).ventaId(100L)
                    .tipoDocumento(TipoDocumento.BOLETA).numeroDocumento("BOL-00000100")
                    .totalNeto(new BigDecimal("10000")).iva(new BigDecimal("1900"))
                    .totalConIva(new BigDecimal("11900")).build();
            when(docRepo.findByVentaId(100L)).thenReturn(Optional.of(doc));
            assertThat(documentoFiscalService.obtenerPorVenta(100L).getNumeroDocumento()).isEqualTo("BOL-00000100");
        }

        @Test @DisplayName("Lanza excepción si no hay documento para la venta")
        void documentoNoExiste() {
            when(docRepo.findByVentaId(200L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> documentoFiscalService.obtenerPorVenta(200L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
