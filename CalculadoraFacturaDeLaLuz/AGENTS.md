# AGENTS.md — Instrucciones y Guía de Desarrollo para Agentes de IA

Este documento define la estructura, estándares y buenas prácticas para cualquier agente de IA o desarrollador que contribuya a la **Calculadora de Factura Eléctrica Java**.

---

## 1. Contexto del Proyecto

Aplicación Java (JDK 21+) que calcula una estimación de la factura eléctrica a partir del consumo horario importado desde un fichero CSV y de los precios de la tarifa regulada (PVPC, indicador ESIOS 1001 para la zona peninsular).

- **Lenguaje / Versión**: Java 21+
- **Entrada Principal**: Archivo CSV con consumo horario y fecha en formato ISO-8601 con zona horaria/desplazamiento UTC.
- **Servicio Externo**: API de ESIOS (Red Eléctrica) vía HTTP (cabecera `x-api-key`).
- **Reglas Configurables**: Catálogo verificado predeterminado en `resources/config/verified-pvpc-rules.properties`; ejemplos no verificados separados en `resources/config/example-pvpc-rules.properties`.

---

## 2. Comandos de Compilación, Ejecución y Generación de Datos

Las clases fuente residen en `src/<paquete>/*.java` y el código compilado se ubica en `out/`.

### PowerShell / Consola
```powershell
# Configurar la variable de entorno para consultar precios de ESIOS
$env:ESIOS_API_TOKEN = "TU_TOKEN_AQUI"

$sources = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }

# Compilar
javac -encoding UTF-8 --release 21 -d out $sources

# Generar datos CSV de prueba
java -cp out GeneradorCSV

# Ejecutar la aplicación principal
java -cp out Main

# Ejecutar las pruebas locales
java -cp out test.InvoiceCalculatorTest
java -cp out test.CsvConsumptionParserTest
java -cp out test.CsvGeneratedFixturesTest
java -cp out test.CsvPathResolutionTest
java -cp out test.EsiosResponseParserTest
java -cp out test.ConsoleFormatterTest
java -cp out test.AdvancedInvoiceCalculatorTest
java -cp out test.MainConsoleAdvancedTest
java -cp out test.RuleCatalogTest
java -cp out test.MainNonInteractiveTest
```

---

## 3. Estado Actual y Componentes Clave

1. **`Main`**: Punto de entrada interactivo y CLI. Admite periodo de facturación por fechas, 2.0TD P1/P2 por defecto y configuración avanzada; consulta ESIOS mediante `ESIOS_API_TOKEN`. La consola usa UTF-8 para entrada y salida, y la compilación debe declarar `-encoding UTF-8`. La exportación interactiva solicita JSON y CSV por separado; una ruta vacía omite solo ese formato.
2. **Catálogos de reglas**: el catálogo verificado predeterminado está vacío hasta registrar valores y fuentes oficiales completas. Los valores heredados solo aparecen en el catálogo de ejemplos y requieren modo `estimate`.
3. **Paquetes**:
   - **`model`**: periodos, lecturas, tramos de potencia, régimen fiscal, cargos y resultados como records Java 21.
   - **`parser`**: `CsvConsumptionParser`, con lectura, validación y resolución de rutas CSV.
   - **`client`**: `EsiosPriceClient` e `EsiosPriceService`, con acceso HTTP y caché de respuestas.
   - **`service`**: `InvoiceCalculator`, motor numérico de la factura.
   - **`console`**: `ConsoleFormatter`, presentación alineada de resultados.
   - **`config`**: catálogo versionado de reglas regulatorias.
   - **`audit`**: exportación de cálculos a JSON y CSV sin token.
   - **`test`**: pruebas locales sin red para parser, cálculo y resolución de rutas.
3. **`GeneradorCSV`**: Herramienta auxiliar para generar escenarios de prueba en CSV:
   - Éxito: mes completo/parcial, huecos horarios/diarios, registro único, formatos CSV mixtos, encabezado invertido y días DST de 23/25 horas.
   - Error: archivos vacíos/sin registros, cabecera o filas inválidas, fecha/zona inválida, granularidad no horaria, consumo inválido/negativo, fecha fuera de periodo y lecturas duplicadas.
   - Los casos de error usan el prefijo `caso_error_`; no representan toda entrada CSV inválida posible.
   - Sin argumento guarda los archivos en `ejemplos`; acepta un directorio de salida opcional.
   - `test.CsvGeneratedFixturesTest` verifica cada fixture contra `CsvConsumptionParser` sin requerir red ni token.
   - `consumo-ejemplo-enero-2026.csv` es un ejemplo existente con separador coma.

## 3.1 Comportamiento del cálculo

- En el flujo interactivo, los registros deben pertenecer al año y mes seleccionados. En el CLI, deben quedar dentro del intervalo indicado mediante `--year`/`--month` o `--start-date`/`--end-date`.
- El término de energía suma, solo para las filas presentes, `consumo × precio PVPC`.
- Los huecos horarios o diarios no se rellenan con consumo cero.
- `BillingPeriod` es independiente de las fechas observadas: admite periodo observado o mes natural.
- Potencia y alquiler usan los días del periodo facturado, aunque falten lecturas en días intermedios.
- Las bases del impuesto eléctrico y del IVA dependen de `TaxTreatment` y `TaxRegime`; el régimen simple mantiene energía y potencia en ambas bases, contador en IVA y el impuesto eléctrico en la base del IVA.
- `InvoiceRequest` configura tarifa de potencia por `SINGLE`, `P1`, `P2` o `P3`, régimen fiscal, cargos adicionales, cobertura y redondeo.
- Un mínimo de impuesto por MWh configurado se aplica a todo el consumo de la solicitud; dejarlo vacío si no corresponde al suministro.
- `InvoiceResult` informa de cobertura observada frente a horas esperadas y advertencias.
- Los importes se calculan con `BigDecimal`; líneas a céntimos con `RoundingMode.HALF_UP`. Las bases fiscales pueden operar sobre importes redondeados o no redondeados según `RoundingPolicy`.
- Los registros se ordenan por instante y una lista vacía debe rechazarse antes de acceder al primer registro.
- El motor debe validar consumos, parámetros y fechas al margen de las validaciones de la consola.
- Los periodos naturales se cuentan con `Europe/Madrid`; cobertura horaria debe respetar días de 23 o 25 horas en cambios DST.
- Cobertura incompleta se advierte o se rechaza según `CoveragePolicy`; no se extrapola consumo.
- El cálculo simple anterior se conserva como adaptador compatible.
- El modo 2.0TD de consola define dos tramos de potencia P1/P2; no asigna horas de energía a dichos tramos, pues la energía se calcula con el precio horario PVPC recibido.
- `RuleCatalog` carga por defecto `verified-pvpc-rules.properties`; los ejemplos se cargan explícitamente con `loadExamples()`. Cada regla real debe tener fuentes estructuradas por campo y taxonomía fiscal/aplicabilidad del mínimo IEE.
- La aplicación admite `--mode real|estimate`; real es el modo predeterminado y rechaza reglas no verificadas, fuentes incompletas, datos ambiguos y sobrescrituras regulatorias. Sin reglas verificadas configuradas, real queda bloqueado.
- En modo interactivo, si el catálogo real está vacío, `Main` ofrece explícitamente continuar en modo `estimate`; para ello exige aceptar la estimación y después confirmar las reglas no verificadas. Nunca cambia de modo sin consentimiento.
- El menú interactivo de territorio se deriva de las reglas disponibles para la fecha y tarifa seleccionadas. No mostrar opciones sin regla ni sustituir automáticamente el territorio elegido.
- En modo no interactivo, `--mode real` (también el predeterminado) falla explícitamente si no encuentra una regla verificada. No se convierte silenciosamente a `estimate`.
- Si la entrada interactiva llega a EOF antes de completar la configuración, `Main` informa que falta entrada en vez de terminar con `NoSuchElementException`.
- Los periodos que atraviesan una frontera de vigencia se rechazan explícitamente; no se mezclan reglas ni se prorratea con información ausente.
- El mínimo IEE se deja vacío y no se aplica salvo que el usuario o una regla verificada lo configure para el suministro y vigencia aplicables.
- Un mínimo IEE manual requiere confirmar `--confirm-iee-minimum-applicability`; registrar si se confirmó y advertir en consola cuando no exista confirmación.
- ESIOS recibe el indicador y `geo_id` configurados. Consola y auditoría guardan zona y rango consultado, nunca el token.
- `Main` admite CLI con `--mode`, `--file`, fechas o año/mes, potencia P1/P2, ajustes fiscales y exportación `--audit-json`/`--audit-csv`. Esas opciones reciben solo directorios, no nombres de archivo; los informes usan nombres predeterminados y, para no sobrescribir, añaden `(1)`, `(2)`, etc. antes de la extensión cuando ya existe un informe. Se crean los directorios intermedios. Las rutas relativas parten del directorio de trabajo; solo son absolutas si se escriben explícitamente desde la raíz. El token sigue exclusivamente en el entorno.
- El CSV admite encabezados habituales y columnas en orden inverso cuando la cabecera permite identificarlas; filas cuarto-horarias se rechazan explícitamente en vez de transformarse.
- La auditoría conserva modo, parámetros no secretos, reglas/fuentes estructuradas, precios horarios usados, líneas brutas y redondeadas, bases fiscales, cobertura y advertencias.
- No afirmar concordancia con facturas reales sin fixtures anonimizados y datos de referencia verificables; los casos sintéticos no son golden tests regulatorios.
- Se acepta el BOM UTF-8 al comienzo del CSV.
- ESIOS consulta el periodo en tramos de siete días y reutiliza una instancia de `HttpClient`.
- La respuesta JSON de ESIOS se interpreta estructuralmente, no con expresiones regulares.
- Los importes se redondean por concepto a céntimos con `HALF_UP` antes de sumar el total.
- Cada tramo ESIOS sin valores se rechaza; si falta un precio para una hora presente en el CSV, el motor de cálculo lo informa.

## 3.2 Resolución de rutas CSV

- Si la ruta termina en `.csv`, sin importar mayúsculas/minúsculas, se conserva.
- Si no termina en `.csv`, se intenta primero con la ruta añadida de `.csv`.
- También se aceptan rutas completas entre comillas simples o dobles.
- No se duplica una extensión `.csv` existente.

## 3.3 Control de excepciones

- El código utiliza excepciones específicas por responsabilidad:
  - `CsvValidationException` para datos inválidos del CSV.
  - `CsvFileException` para archivos no encontrados, denegados o no legibles.
  - `EsiosConfigurationException` para una configuración ESIOS incompleta.
  - `EsiosApiException` para errores HTTP, tiempos de espera, interrupciones y respuestas inválidas de ESIOS.
  - `InvoiceCalculationException` para errores propios del motor de cálculo.
- No se usan `catch (Exception)` ni `catch (RuntimeException)`.
- Las rutas inválidas se detectan con `InvalidPathException`.
- Las lecturas del CSV distinguen `NoSuchFileException`, `AccessDeniedException` e `IOException`.
- Los mensajes del parser incluyen el número de línea cuando el dato proviene de una fila concreta.

---

## 4. Buenas Prácticas y Estándares de Código

Cualquier cambio o refactorización realizada por agentes de IA debe adherirse estrictamente a las siguientes directrices:

### A. Seguridad y Manejo de Secretos
- **Nunca hardcodear tokens de API**: `ESIOS_API_TOKEN` debe ser leído desde variables de entorno.
- **Protección del repositorio**: Asegurar que tokens o datos sensibles no se incluyan en commits.
- **Verificación de secretos**: Antes de ejecutar la API, validar que el token esté presente y notificar al usuario con claridad si falta.

### B. Precisión Financiera y Numérica
- **Evitar `float` / `double` para dinero**: Los cálculos monetarios (término de energía, potencia, IVA, impuesto eléctrico) deben utilizar `BigDecimal` o trabajar en céntimos enteros para evitar errores de redondeo de punto flotante.
- **Escalas y Redondeo**: Definir explícitamente la escala y la regla de redondeo (`RoundingMode.HALF_UP`) al realizar operaciones monetarias.

### C. Manejo de Fechas y Zonas Horarias (`java.time`)
- Utilizar `ZonedDateTime` o `OffsetDateTime` para la ingesta y manipulación de marcas temporales.
- Mantener la zona horaria (Península) al cruzar los datos del CSV con los precios de ESIOS.
- Tratar adecuadamente el cambio de hora (horario de verano/invierno) y registros al inicio de cada hora (`T07:00+02:00`).

### D. Parsing y Validación Rigurosa de CSV
- **Soporte de separadores**: Admitir `;`, `,` o espacios como delimitadores de columna.
- **Números y comas decimales**: Manejar tanto `.` como `,` como separadores decimales en el consumo.
- **Validaciones de negocio**:
  - Rechazar archivos vacíos o con fechas duplicadas.
  - Rechazar registros fuera del año/mes seleccionado.
  - Garantizar que los consumos no sean negativos.
  - Soportar huecos entre horas/días sin asumir consumo cero automático para horas omitidas.

### E. Arquitectura y Separación de Responsabilidades
Al refactorizar o añadir nuevas funcionalidades, desacoplar el código en módulos con responsabilidades únicas:
- **`model`**: DTOs inmutables (utilizar `record` de Java 21 para representar lecturas horarias, precios PVPC y resúmenes de factura).
- **`parser`**: Lógica aislada de lectura y validación del CSV.
- **`client`**: Cliente HTTP para la API de ESIOS con control de errores HTTP (401, 403, 500, timeouts).
- **`service`**: Motor de cálculo numérico de la factura (aplicación de tarifas, impuestos y desgloses).
- **`ui` / `console`**: Formateo de entrada/salida por consola con desgloses alineados.

### F. Tratamiento Riguroso y Específico de Excepciones
- **Prohibido el uso de bloques `catch` genéricos**: No utilizar `catch (Exception e)` ni `catch (RuntimeException e)` para silenciar o empaquetar errores de forma indiscriminada.
- **Tratamiento de la excepción concreta**: Todas las excepciones previsibles deben ser capturadas en su clase específica y tratadas individualmente:
  - `NumberFormatException`: Capturar específicamente al parsear consumos, importes numéricos o enteros desde el CSV o la consola.
  - `DateTimeParseException`: Capturar de forma explícita al procesar fechas y marcas de tiempo ISO-8601 mal formadas.
  - `FileNotFoundException` / `IOException`: Manejar adecuadamente errores de localización, apertura o lectura del fichero CSV.
  - `HttpTimeoutException` / `InterruptedException` / `IOException`: Diferenciar los errores de red, expiración de tiempo o fallos en la consulta HTTP a la API de ESIOS.
- **Contexto explicativo**: Cada bloque `catch` específico debe ofrecer información contextual clara (por ejemplo, indicando el número de línea exacto del CSV donde falló el parseo de un número o fecha) en lugar de relanzar una excepción genérica o continuar con datos corruptos.

### G. Estrategia de Testing y Mocks
- Escribir pruebas unitarias aisladas para el motor de cálculo y el parser de CSV sin dependencia de la red.
- Implementar un cliente ESIOS mockeable o con respuestas en caché para ejecutar tests de integración sin consumir cuota de la API ni requerir un token real durante los tests automáticos.
- Utilizar los ficheros generados por `GeneradorCSV` para validar casos de borde (huecos entre horas, periodos parciales, registros únicos).

### H. Estilo funcional
- Preferir programación funcional de Java (streams, lambdas, referencias a métodos y transformaciones inmutables) para filtrar, transformar y agregar colecciones siempre que mejore la claridad y sea adecuada al flujo.
- No forzar streams en lógica con efectos secundarios o control de flujo complejo, ni asumir que mejoran el rendimiento sin medirlo.

---

## 5. Directrices para el Agente de IA (AI Coding Rules)

1. **Cambios Incrementales**: Realizar modificaciones modulares comprobando la compilación mediante el comando de PowerShell descrito anteriormente tras cada cambio relevante.
2. **Preservar Valores de Ejemplo**: El catálogo de ejemplos usa para 2.0TD peajes y cargos oficiales de 2026 convertidos a €/kW/día, pero no incluye el coste fijo de comercialización del PVPC y no representa el precio total de potencia facturado. El alquiler de ejemplo deriva de la tarifa de 0,81 €/mes publicada para 2008; su vigencia actual y aplicación al equipo concreto no están confirmadas. Ambos deben seguir marcados como incompletos/ilustrativos; no etiquetarlos como tarifas actuales verificadas ni copiarlos al catálogo real. El ejemplo usa el tipo general de IEE publicado por la AEAT (5,11269632 %), pero no modela la reducción temporal al 0,5 % aplicable del 22 de marzo al 31 de mayo de 2026 ni sus condiciones. Los porcentajes de IVA, IGIC e IPSI de ejemplo requieren vigencia y aplicabilidad verificadas; IGIC 7 % e IPSI 4 % son aproximaciones generales, no tipos del suministro eléctrico confirmados.
3. **No romper la compatibilidad de lectura**: Conservar el soporte flexible para delimitadores en el CSV.
4. **Tratamiento Explícito de Excepciones**: Al añadir o modificar métodos, asegurar que cada ruta de error potencial tenga su correspondiente bloque `try-catch` especializado.
5. **Validación Automática**: Compilar con `javac -encoding UTF-8 --release 21 -d out $sources` y ejecutar las diez pruebas listadas en la sección de comandos. Las pruebas deben usar el servicio ESIOS inyectado o simulado; no requieren token ni llamadas de red. `CsvGeneratedFixturesTest` genera sus propios casos en un directorio temporal. Ejecuta `GeneradorCSV` solo cuando necesites generar fixtures accesibles para probar manualmente. No ejecutes una consulta real a ESIOS como parte de las pruebas automáticas.
