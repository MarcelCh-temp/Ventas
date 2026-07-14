package vetnova.ventas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vetnova.ventas.client.InventarioClient;
import vetnova.ventas.client.dto.MovimientoRequestDTO;
import vetnova.ventas.client.dto.ProductoDTO;
import vetnova.ventas.dto.*;
import vetnova.ventas.exception.ResourceNotFoundException;
import vetnova.ventas.exception.VentaYaProcesadaException;
import vetnova.ventas.model.*;
import vetnova.ventas.repository.CarritoCompraRepository;
import vetnova.ventas.repository.DetalleVentaRepository;
import vetnova.ventas.repository.ItemCarritoRepository;
import vetnova.ventas.repository.VentaRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("VentaService - pruebas unitarias con 100% de cobertura")
class VentaServiceTest {

    private static final Long SUCURSAL_WEB_ID = 1L;

    @Mock private VentaRepository ventaRepo;
    @Mock private DetalleVentaRepository detalleRepo;
    @Mock private CarritoCompraRepository carritoRepo;
    @Mock private ItemCarritoRepository itemRepo;
    @Mock private InventarioClient inventarioClient;

    private VentaService ventaService;
    private Venta ventaPendiente;

    @BeforeEach
    void setUp() {
        ventaService = new VentaService(ventaRepo, detalleRepo, carritoRepo, itemRepo, inventarioClient, SUCURSAL_WEB_ID);
        ventaPendiente = Venta.builder().id(100L).clienteId(50L).sucursalId(2L).usuarioId(10L)
                .tipoVenta(TipoVenta.SUCURSAL).estado(EstadoVenta.PENDIENTE)
                .subtotal(new BigDecimal("20000")).descuento(BigDecimal.ZERO).total(new BigDecimal("20000")).build();
    }

    @Nested @DisplayName("Consultas")
    class Consultas {

        @Test @DisplayName("Lista todas las ventas")
        void listarTodas() {
            when(ventaRepo.findAll()).thenReturn(List.of(ventaPendiente));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of());
            assertThat(ventaService.listarTodas()).hasSize(1);
        }

        @Test @DisplayName("Obtiene venta por ID existente")
        void obtenerPorId() {
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaPendiente));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of());
            assertThat(ventaService.obtenerPorId(100L).getId()).isEqualTo(100L);
        }

        @Test @DisplayName("Lista ventas por cliente")
        void listarPorCliente() {
            when(ventaRepo.findByClienteId(50L)).thenReturn(List.of(ventaPendiente));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of());
            assertThat(ventaService.listarPorCliente(50L)).hasSize(1);
        }

        @Test @DisplayName("Lista ventas por sucursal")
        void listarPorSucursal() {
            when(ventaRepo.findBySucursalId(2L)).thenReturn(List.of(ventaPendiente));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of());
            assertThat(ventaService.listarPorSucursal(2L)).hasSize(1);
        }

        @Test @DisplayName("Lanza excepción si la venta no existe")
        void ventaNoExiste() {
            when(ventaRepo.findById(999L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> ventaService.obtenerPorId(999L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested @DisplayName("crearVentaDirecta()")
    class CrearVentaDirecta {

        @Test @DisplayName("Calcula subtotal y total con descuento")
        void creaConDescuento() {
            ProductoDTO prod = new ProductoDTO(7L, "Shampoo", new BigDecimal("10000"), true);
            VentaRequest req = new VentaRequest(50L, 2L, 10L, MetodoPago.EFECTIVO,
                    new BigDecimal("1000"), null, List.of(new ItemVentaRequest(7L, 1)));
            when(inventarioClient.obtenerProducto(7L)).thenReturn(prod);
            when(ventaRepo.save(any())).thenAnswer(inv -> { Venta v = inv.getArgument(0); v.setId(200L); return v; });
            when(detalleRepo.findByVentaId(200L)).thenReturn(List.of());

            VentaResponse resp = ventaService.crearVentaDirecta(req);

            assertThat(resp.getTotal()).isEqualByComparingTo("9000");
        }

        @Test @DisplayName("Usa ZERO como descuento cuando no se provee")
        void creaConDescuentoNull() {
            ProductoDTO prod = new ProductoDTO(7L, "Shampoo", new BigDecimal("10000"), true);
            VentaRequest req = new VentaRequest(50L, 2L, 10L, MetodoPago.EFECTIVO,
                    null, null, List.of(new ItemVentaRequest(7L, 1))); // descuento null
            when(inventarioClient.obtenerProducto(7L)).thenReturn(prod);
            when(ventaRepo.save(any())).thenAnswer(inv -> { Venta v = inv.getArgument(0); v.setId(200L); return v; });
            when(detalleRepo.findByVentaId(200L)).thenReturn(List.of());

            VentaResponse resp = ventaService.crearVentaDirecta(req);

            assertThat(resp.getTotal()).isEqualByComparingTo("10000");
            assertThat(resp.getDescuento()).isEqualByComparingTo("0");
        }
    }

    @Nested @DisplayName("confirmarCarrito()")
    class ConfirmarCarrito {

        @Test @DisplayName("Convierte un carrito activo con ítems en venta PENDIENTE")
        void confirmaCarritoActivo() {
            CarritoCompra carrito = CarritoCompra.builder().id(5L).clienteId(50L).estado(EstadoCarrito.ACTIVO).build();
            ItemCarrito item = ItemCarrito.builder().id(1L).carritoId(5L).productoId(7L)
                    .nombreProducto("Vacuna").precioUnitario(new BigDecimal("15000")).cantidad(1).build();
            when(carritoRepo.findById(5L)).thenReturn(Optional.of(carrito));
            when(itemRepo.findByCarritoId(5L)).thenReturn(List.of(item));
            when(ventaRepo.save(any())).thenAnswer(inv -> { Venta v = inv.getArgument(0); v.setId(300L); return v; });
            when(detalleRepo.findByVentaId(300L)).thenReturn(List.of());

            VentaResponse resp = ventaService.confirmarCarrito(5L);

            assertThat(resp.getTipoVenta()).isEqualTo(TipoVenta.WEB);
            assertThat(resp.getTotal()).isEqualByComparingTo("15000");
            assertThat(carrito.getEstado()).isEqualTo(EstadoCarrito.COMPLETADO);
        }

        @Test @DisplayName("Lanza excepción si el carrito no existe")
        void carritoNoExiste() {
            when(carritoRepo.findById(99L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> ventaService.confirmarCarrito(99L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test @DisplayName("Lanza excepción si el carrito no está activo")
        void carritoNoActivo() {
            CarritoCompra completado = CarritoCompra.builder().id(5L).estado(EstadoCarrito.COMPLETADO).build();
            when(carritoRepo.findById(5L)).thenReturn(Optional.of(completado));
            assertThatThrownBy(() -> ventaService.confirmarCarrito(5L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test @DisplayName("Lanza excepción si el carrito está vacío")
        void carritoVacio() {
            CarritoCompra carrito = CarritoCompra.builder().id(5L).estado(EstadoCarrito.ACTIVO).build();
            when(carritoRepo.findById(5L)).thenReturn(Optional.of(carrito));
            when(itemRepo.findByCarritoId(5L)).thenReturn(List.of());
            assertThatThrownBy(() -> ventaService.confirmarCarrito(5L))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("vacío");
        }
    }

    @Nested @DisplayName("pagar()")
    class Pagar {

        @Test @DisplayName("Paga la venta y registra SALIDA en sucursal de la venta")
        void pagaVentaEnSucursal() {
            DetalleVenta det = DetalleVenta.builder().ventaId(100L).productoId(7L)
                    .cantidad(2).precioUnitario(new BigDecimal("9000")).subtotalLinea(new BigDecimal("18000")).build();
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaPendiente));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of(det));
            when(ventaRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            VentaResponse resp = ventaService.pagar(100L, new PagarVentaRequest(MetodoPago.EFECTIVO));

            assertThat(resp.getEstado()).isEqualTo(EstadoVenta.PAGADA);
            ArgumentCaptor<MovimientoRequestDTO> cap = ArgumentCaptor.forClass(MovimientoRequestDTO.class);
            verify(inventarioClient).registrarSalida(cap.capture());
            assertThat(cap.getValue().getSucursalId()).isEqualTo(2L); // sucursal de la venta, no web
        }

        @Test @DisplayName("Usa la sucursal web si la venta no tiene sucursal (compra online)")
        void pagaVentaOnlineUsaSucursalWeb() {
            Venta ventaWeb = Venta.builder().id(101L).clienteId(50L).sucursalId(null)
                    .tipoVenta(TipoVenta.WEB).estado(EstadoVenta.PENDIENTE)
                    .subtotal(new BigDecimal("5000")).descuento(BigDecimal.ZERO).total(new BigDecimal("5000")).build();
            DetalleVenta det = DetalleVenta.builder().ventaId(101L).productoId(9L)
                    .cantidad(1).precioUnitario(new BigDecimal("5000")).subtotalLinea(new BigDecimal("5000")).build();
            when(ventaRepo.findById(101L)).thenReturn(Optional.of(ventaWeb));
            when(detalleRepo.findByVentaId(101L)).thenReturn(List.of(det));
            when(ventaRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

            ventaService.pagar(101L, new PagarVentaRequest(MetodoPago.TRANSFERENCIA));

            ArgumentCaptor<MovimientoRequestDTO> cap = ArgumentCaptor.forClass(MovimientoRequestDTO.class);
            verify(inventarioClient).registrarSalida(cap.capture());
            assertThat(cap.getValue().getSucursalId()).isEqualTo(SUCURSAL_WEB_ID);
        }

        @Test @DisplayName("Lanza excepción si la venta ya fue procesada")
        void rechazaVentaYaProcesada() {
            ventaPendiente.setEstado(EstadoVenta.PAGADA);
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaPendiente));
            assertThatThrownBy(() -> ventaService.pagar(100L, new PagarVentaRequest(MetodoPago.EFECTIVO)))
                    .isInstanceOf(VentaYaProcesadaException.class);
            verify(inventarioClient, never()).registrarSalida(any());
        }
    }

    @Nested @DisplayName("cancelar()")
    class Cancelar {

        @Test @DisplayName("Cancela una venta pendiente")
        void cancelaPendiente() {
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaPendiente));
            when(ventaRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(detalleRepo.findByVentaId(100L)).thenReturn(List.of());

            assertThat(ventaService.cancelar(100L).getEstado()).isEqualTo(EstadoVenta.CANCELADA);
        }

        @Test @DisplayName("Lanza excepción al intentar cancelar una venta ya pagada")
        void rechazaCancelarPagada() {
            ventaPendiente.setEstado(EstadoVenta.PAGADA);
            when(ventaRepo.findById(100L)).thenReturn(Optional.of(ventaPendiente));
            assertThatThrownBy(() -> ventaService.cancelar(100L))
                    .isInstanceOf(VentaYaProcesadaException.class);
            verify(ventaRepo, never()).save(any());
        }
    }
}
