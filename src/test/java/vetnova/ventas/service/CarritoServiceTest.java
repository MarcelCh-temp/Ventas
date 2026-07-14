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
import vetnova.ventas.client.dto.ProductoDTO;
import vetnova.ventas.client.dto.VerificarStockRequestDTO;
import vetnova.ventas.client.dto.VerificarStockResponseDTO;
import vetnova.ventas.dto.ActualizarCantidadRequest;
import vetnova.ventas.dto.CarritoResponse;
import vetnova.ventas.dto.ItemCarritoRequest;
import vetnova.ventas.exception.ResourceNotFoundException;
import vetnova.ventas.exception.StockNoDisponibleException;
import vetnova.ventas.model.CarritoCompra;
import vetnova.ventas.model.EstadoCarrito;
import vetnova.ventas.model.ItemCarrito;
import vetnova.ventas.repository.CarritoCompraRepository;
import vetnova.ventas.repository.ItemCarritoRepository;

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
@DisplayName("CarritoService - pruebas unitarias con 100% de cobertura")
class CarritoServiceTest {

    private static final Long SUCURSAL_WEB_ID = 1L;

    @Mock private CarritoCompraRepository carritoRepo;
    @Mock private ItemCarritoRepository itemRepo;
    @Mock private InventarioClient inventarioClient;

    private CarritoService carritoService;

    private CarritoCompra carritoActivo;
    private ProductoDTO alimentoGato;

    @BeforeEach
    void setUp() {
        carritoService = new CarritoService(carritoRepo, itemRepo, inventarioClient, SUCURSAL_WEB_ID);
        carritoActivo = CarritoCompra.builder().id(1L).clienteId(50L).estado(EstadoCarrito.ACTIVO).build();
        alimentoGato = new ProductoDTO(7L, "Alimento Gato 10kg", new BigDecimal("38000"), true);
    }

    @Nested @DisplayName("obtenerCarritoActivo()")
    class ObtenerCarritoActivo {

        @Test @DisplayName("Reutiliza el carrito activo existente")
        void reutilizaExistente() {
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of());

            CarritoResponse resp = carritoService.obtenerCarritoActivo(50L);

            assertThat(resp.getId()).isEqualTo(1L);
            verify(carritoRepo, never()).save(any());
        }

        @Test @DisplayName("Crea carrito nuevo si el cliente no tiene uno activo")
        void creaCarritoNuevo() {
            when(carritoRepo.findByClienteIdAndEstado(99L, EstadoCarrito.ACTIVO)).thenReturn(Optional.empty());
            when(carritoRepo.save(any())).thenAnswer(inv -> {
                CarritoCompra c = inv.getArgument(0);
                c.setId(5L);
                return c;
            });
            when(itemRepo.findByCarritoId(5L)).thenReturn(List.of());

            CarritoResponse resp = carritoService.obtenerCarritoActivo(99L);

            assertThat(resp.getEstado()).isEqualTo(EstadoCarrito.ACTIVO);
            verify(carritoRepo).save(any(CarritoCompra.class));
        }
    }

    @Nested @DisplayName("agregarItem()")
    class AgregarItem {

        @Test @DisplayName("Agrega un producto nuevo con stock suficiente")
        void agregaProductoNuevo() {
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(inventarioClient.obtenerProducto(7L)).thenReturn(alimentoGato);
            when(itemRepo.findByCarritoIdAndProductoId(1L, 7L)).thenReturn(Optional.empty());
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(true, List.of()));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of());

            carritoService.agregarItem(50L, new ItemCarritoRequest(7L, 2));

            ArgumentCaptor<ItemCarrito> cap = ArgumentCaptor.forClass(ItemCarrito.class);
            verify(itemRepo).save(cap.capture());
            assertThat(cap.getValue().getNombreProducto()).isEqualTo("Alimento Gato 10kg");
        }

        @Test @DisplayName("Suma la cantidad si el producto ya estaba en el carrito")
        void sumaCantidadItemExistente() {
            ItemCarrito existente = ItemCarrito.builder().id(20L).carritoId(1L).productoId(7L)
                    .nombreProducto("Alimento Gato 10kg").precioUnitario(new BigDecimal("38000")).cantidad(2).build();
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(inventarioClient.obtenerProducto(7L)).thenReturn(alimentoGato);
            when(itemRepo.findByCarritoIdAndProductoId(1L, 7L)).thenReturn(Optional.of(existente));
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(true, List.of()));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of(existente));

            carritoService.agregarItem(50L, new ItemCarritoRequest(7L, 3));

            assertThat(existente.getCantidad()).isEqualTo(5); // 2 + 3
        }

        @Test @DisplayName("Verifica la cantidad TOTAL (existente + nueva) contra el stock")
        void verificaCantidadTotalContraStock() {
            ItemCarrito existente = ItemCarrito.builder().id(20L).carritoId(1L).productoId(7L)
                    .cantidad(4).precioUnitario(new BigDecimal("38000")).build();
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(inventarioClient.obtenerProducto(7L)).thenReturn(alimentoGato);
            when(itemRepo.findByCarritoIdAndProductoId(1L, 7L)).thenReturn(Optional.of(existente));
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(true, List.of()));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of(existente));

            carritoService.agregarItem(50L, new ItemCarritoRequest(7L, 3));

            ArgumentCaptor<VerificarStockRequestDTO> cap = ArgumentCaptor.forClass(VerificarStockRequestDTO.class);
            verify(inventarioClient).verificarDisponibilidad(cap.capture());
            assertThat(cap.getValue().getItems().get(0).getCantidad()).isEqualTo(7); // 4 + 3
            assertThat(cap.getValue().getSucursalId()).isEqualTo(SUCURSAL_WEB_ID);
        }

        @Test @DisplayName("Lanza excepción si no hay stock suficiente")
        void rechazaSiNoHayStock() {
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(inventarioClient.obtenerProducto(7L)).thenReturn(alimentoGato);
            when(itemRepo.findByCarritoIdAndProductoId(1L, 7L)).thenReturn(Optional.empty());
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(false, List.of("Alimento Gato 10kg")));

            assertThatThrownBy(() -> carritoService.agregarItem(50L, new ItemCarritoRequest(7L, 100)))
                    .isInstanceOf(StockNoDisponibleException.class);
            verify(itemRepo, never()).save(any());
        }

        @Test @DisplayName("Lanza excepción si el producto está inactivo")
        void rechazaProductoInactivo() {
            ProductoDTO inactivo = new ProductoDTO(8L, "Collar descontinuado", new BigDecimal("5000"), false);
            when(carritoRepo.findByClienteIdAndEstado(50L, EstadoCarrito.ACTIVO))
                    .thenReturn(Optional.of(carritoActivo));
            when(inventarioClient.obtenerProducto(8L)).thenReturn(inactivo);

            assertThatThrownBy(() -> carritoService.agregarItem(50L, new ItemCarritoRequest(8L, 1)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(inventarioClient, never()).verificarDisponibilidad(any());
        }
    }

    @Nested @DisplayName("actualizarCantidad()")
    class ActualizarCantidad {

        @Test @DisplayName("Actualiza la cantidad cuando hay stock suficiente")
        void actualizaConStock() {
            ItemCarrito item = ItemCarrito.builder().id(20L).carritoId(1L).productoId(7L)
                    .precioUnitario(new BigDecimal("38000")).cantidad(2).build();
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findById(20L)).thenReturn(Optional.of(item));
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(true, List.of()));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of(item));

            carritoService.actualizarCantidad(1L, 20L, new ActualizarCantidadRequest(6));

            assertThat(item.getCantidad()).isEqualTo(6);
        }

        @Test @DisplayName("Lanza excepción si no hay stock suficiente al actualizar")
        void rechazaSiNoHayStockAlActualizar() {
            ItemCarrito item = ItemCarrito.builder().id(20L).carritoId(1L).productoId(7L).cantidad(2).build();
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findById(20L)).thenReturn(Optional.of(item));
            when(inventarioClient.verificarDisponibilidad(any()))
                    .thenReturn(new VerificarStockResponseDTO(false, List.of("Alimento Gato 10kg")));

            assertThatThrownBy(() -> carritoService.actualizarCantidad(1L, 20L, new ActualizarCantidadRequest(999)))
                    .isInstanceOf(StockNoDisponibleException.class);
        }

        @Test @DisplayName("Lanza excepción si el carrito no existe")
        void carritoNoExiste() {
            when(carritoRepo.findById(99L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> carritoService.actualizarCantidad(99L, 20L, new ActualizarCantidadRequest(1)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test @DisplayName("Lanza excepción si el item no existe")
        void itemNoExiste() {
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findById(404L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> carritoService.actualizarCantidad(1L, 404L, new ActualizarCantidadRequest(1)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested @DisplayName("eliminarItem()")
    class EliminarItem {

        @Test @DisplayName("Elimina el item del carrito")
        void eliminaItem() {
            ItemCarrito item = ItemCarrito.builder().id(20L).carritoId(1L).build();
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findById(20L)).thenReturn(Optional.of(item));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of());

            carritoService.eliminarItem(1L, 20L);

            verify(itemRepo).delete(item);
        }

        @Test @DisplayName("Lanza excepción si el item pertenece a otro carrito")
        void rechazaItemDeOtroCarrito() {
            ItemCarrito itemAjeno = ItemCarrito.builder().id(20L).carritoId(99L).build();
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findById(20L)).thenReturn(Optional.of(itemAjeno));

            assertThatThrownBy(() -> carritoService.eliminarItem(1L, 20L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested @DisplayName("vaciarCarrito()")
    class VaciarCarrito {

        @Test @DisplayName("Elimina todos los items del carrito")
        void vacia() {
            when(carritoRepo.findById(1L)).thenReturn(Optional.of(carritoActivo));
            when(itemRepo.findByCarritoId(1L)).thenReturn(List.of());

            CarritoResponse resp = carritoService.vaciarCarrito(1L);

            verify(itemRepo).deleteByCarritoId(1L);
            assertThat(resp.getTotal()).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }
}
