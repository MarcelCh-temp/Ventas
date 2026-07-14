# Microservicio de Ventas - VetNova

## Descripción
Microservicio encargado de gestionar el proceso completo de venta en la clínica veterinaria VetNova. Soporta dos flujos: venta directa en caja (sucursal) y venta por catálogo web a través de un carrito de compras. Coordina con Inventario para verificar y descontar stock, y con Autenticación para identificar al cliente. Una vez pagada la venta, genera automáticamente el documento fiscal correspondiente (boleta o factura).

## Integrantes
- Sebastián Miranda
- Vicente Provoste
- Bastián Chamblas

## Tecnologías
- Java 25
- Spring Boot 4.1.0
- MySQL
- RestTemplate (comunicación HTTP con Autenticación e Inventario)
- JUnit 5 + Mockito + AssertJ
- JaCoCo (cobertura mínima 100%)
- Swagger / OpenAPI (springdoc-openapi 3.0.3)

## Endpoints principales

### Carrito de compras (`/api/carrito`)
| Método | Ruta | Descripción |
|--------|------|-------------|
| GET | /api/carrito/cliente/{clienteId} | Obtener (o crear) el carrito activo del cliente |
| POST | /api/carrito/cliente/{clienteId}/items | Agregar producto al carrito |
| PUT | /api/carrito/{carritoId}/items/{itemId} | Actualizar cantidad de un ítem |
| DELETE | /api/carrito/{carritoId}/items/{itemId} | Eliminar ítem del carrito |
| DELETE | /api/carrito/{carritoId}/vaciar | Vaciar el carrito completo |

### Ventas (`/api/ventas`)
| Método | Ruta | Descripción |
|--------|------|-------------|
| GET | /api/ventas | Listar todas las ventas |
| GET | /api/ventas/{id} | Obtener venta por ID |
| GET | /api/ventas/cliente/{clienteId} | Ventas de un cliente |
| GET | /api/ventas/sucursal/{sucursalId} | Ventas de una sucursal |
| POST | /api/ventas | Crear venta directa en caja |
| POST | /api/ventas/carrito/{carritoId}/confirmar | Confirmar carrito como venta pendiente |
| POST | /api/ventas/{id}/pagar | Registrar pago (descuenta stock en Inventario) |
| PATCH | /api/ventas/{id}/cancelar | Cancelar venta pendiente |

### Documentos fiscales (`/api/documentos`)
| Método | Ruta | Descripción |
|--------|------|-------------|
| GET | /api/documentos/venta/{ventaId} | Obtener documento fiscal de una venta |
| POST | /api/documentos/venta/{ventaId}/boleta | Emitir boleta |
| POST | /api/documentos/venta/{ventaId}/factura | Emitir factura con razón social |

## Flujos de negocio

### Venta en sucursal (caja)
1. `POST /api/ventas` con los productos y cantidades → consulta precios actuales a Inventario → crea venta en estado `PENDIENTE`
2. `POST /api/ventas/{id}/pagar` → registra movimiento `SALIDA` en Inventario por cada producto → cambia estado a `PAGADA`
3. `POST /api/documentos/venta/{id}/boleta` → calcula neto + IVA y emite el documento

### Venta web (carrito)
1. `POST /api/carrito/cliente/{id}/items` → verifica stock disponible en Inventario antes de agregar
2. `POST /api/ventas/carrito/{carritoId}/confirmar` → convierte el carrito en venta `PENDIENTE`
3. `POST /api/ventas/{id}/pagar` → descuenta stock de la bodega web central
4. `POST /api/documentos/venta/{id}/boleta` o `/factura` → emite el documento fiscal

## Métodos de pago disponibles
`EFECTIVO` · `DEBITO` · `CREDITO` · `TRANSFERENCIA`

## Comunicación con otros microservicios
| Destino | Propósito |
|---------|-----------|
| Autenticación `:8081` | Valida tokens de sesión; obtiene RUT del cliente para documentos fiscales |
| Inventario `:8085` | Verifica disponibilidad de stock antes de agregar al carrito; registra movimientos de `SALIDA` al pagar |

## Documentación Swagger
- Local: http://localhost:8086/swagger-ui/index.html
- JSON: http://localhost:8086/v3/api-docs

## Base de datos
- Nombre: `vetnova_ventas`
- Motor: MySQL
- Tablas principales: `carritos_compra`, `items_carrito`, `ventas`, `detalles_venta`, `documentos_fiscales`

## Variables de configuración relevantes
| Propiedad | Valor por defecto | Descripción |
|-----------|-------------------|-------------|
| `vetnova.auth.url` | http://localhost:8081 | URL del microservicio de Autenticación |
| `vetnova.inventario.url` | http://localhost:8085 | URL del microservicio de Inventario |
| `vetnova.inventario.sucursal-web-id` | 1 | ID de la bodega central usada para descontar stock de ventas web |

## Ejecución local
1. Tener XAMPP corriendo con MySQL activo
2. Asegurarse de que la base de datos `vetnova_ventas` existe
3. Asegurarse de que los microservicios de **Autenticación** (`:8081`) e **Inventario** (`:8085`) están corriendo
4. Ajustar usuario y contraseña en `application.properties`
5. Ejecutar:
```bash
./mvnw spring-boot:run
```
6. El servicio estará disponible en el puerto **8086**

## Pruebas unitarias
```bash
./mvnw test
```

## Cobertura de código
```bash
./mvnw verify
```
El reporte HTML se genera en `target/site/jacoco/index.html`. El build falla si la cobertura de líneas cae por debajo del **100%** en las clases de servicio, controladores y manejo de excepciones.
