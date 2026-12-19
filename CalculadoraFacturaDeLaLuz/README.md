# Calculadora de factura eléctrica

Aplicación Java 17 que calcula una estimación de la factura eléctrica a partir de consumos horarios almacenados en un CSV y de los precios PVPC del indicador ESIOS 1001.

## Requisitos

- JDK 17 o posterior.
- Conexión a Internet para consultar ESIOS.
- Un token personal de ESIOS, disponible en [esios.ree.es/es/token](https://www.esios.ree.es/es/token).

El token se obtiene exclusivamente de la variable de entorno `ESIOS_API_TOKEN` y se envía mediante la cabecera `x-api-key`. No se acepta como argumento de línea de comandos ni se guarda en el código.

## Configuración del token

En PowerShell:

```powershell
$env:ESIOS_API_TOKEN = "PEGA_AQUI_TU_TOKEN"
if ($env:ESIOS_API_TOKEN) { "Token configurado" } else { "Falta el token" }
```

También puede configurarse para el usuario:

```powershell
[Environment]::SetEnvironmentVariable("ESIOS_API_TOKEN", "PEGA_AQUI_TU_TOKEN", "User")
```

En IntelliJ, añade `ESIOS_API_TOKEN=tu_token` en **Run → Edit Configurations → Environment variables**.

## Comandos de compilación, ejecución y generación de datos

Las clases fuente residen en `src/<paquete>/*.java` y el código compilado se ubica en `out/`.

Desde la carpeta del proyecto:

```powershell
# Configurar la variable de entorno para el token de ESIOS (OBLIGATORIO para Main)
$env:ESIOS_API_TOKEN = "TU_TOKEN_AQUI"

$sources = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }

# Compilar
javac --release 17 -d out $sources

# Generar datos CSV de prueba
java -cp out GeneradorCSV

# Ejecutar la aplicación principal
java -cp out Main

# Ejecutar las pruebas locales
java -cp out test.InvoiceCalculatorTest
java -cp out test.CsvConsumptionParserTest
java -cp out test.CsvPathResolutionTest
java -cp out test.EsiosResponseParserTest
java -cp out test.ConsoleFormatterTest
```

`GeneradorCSV` y las pruebas son independientes de ESIOS. `Main` requiere un token válido y conexión de red.

## Estructura del proyecto

- `Main`: punto de entrada y flujo interactivo de consola.
- `GeneradorCSV`: genera escenarios horarios de prueba.
- `model`: `ConsumptionRecord`, `HourlyRecord` e `InvoiceSummary`, representados mediante records Java 17.
- `parser`: lectura, validación y resolución de rutas CSV.
- `client`: cliente HTTP de ESIOS, interfaz mockeable y caché de respuestas.
- La respuesta JSON de ESIOS se parsea estructuralmente, sin expresiones regulares.
- `service`: motor de cálculo financiero.
- `console`: formato y presentación alineada de resultados.
- `test`: pruebas locales aisladas del motor, parser y rutas.

## Entrada CSV

Se admiten `;`, `,` y espacios como separadores:

```text
fecha-hora;consumo_kWh
2026-08-05T07:00+02:00;0,555
2026-08-05T08:00+02:00,0.555
2026-08-05T09:00+02:00 0.555
```

Reglas de validación:

- La fecha debe incluir zona horaria o desplazamiento UTC.
- La fecha debe coincidir con el inicio de una hora.
- El consumo debe ser un número no negativo.
- Se aceptan `.` y `,` como separadores decimales.
- No se admiten CSV vacíos, fechas fuera del mes seleccionado ni fechas duplicadas.
- Los huecos horarios o diarios se excluyen del consumo; no se rellenan con consumo cero.
- Se admite un BOM UTF-8 al comienzo del archivo.
- Los registros se ordenan por instante antes de calcularlos.

### Resolución de rutas

Al introducir la ruta se puede omitir o incluir la extensión CSV:

- `documento` busca `documento.csv`.
- `documento.csv` conserva la ruta.
- `documento.CSV` conserva la mayúscula sin duplicar la extensión.
- Se admiten rutas entre comillas simples o dobles.

## Cálculo

Para cada fila presente, el programa empareja el consumo con el precio horario de ESIOS y calcula:

- Término de energía: suma de `consumo × precio`.
- Precio medio ponderado.
- Tres horas con el PVPC más caro y las tres más barato.
- Término de potencia.
- Impuesto eléctrico.
- Alquiler del contador.
- IVA.
- Total estimado.

El término de potencia y el alquiler cubren los días de calendario desde la primera hasta la última fecha presente en el CSV, ambas inclusive. Si el CSV empieza después del día 1 o termina antes del final del mes, no se completa automáticamente el mes.

El resumen de consola diferencia el mes seleccionado del rango horario real registrado e informa los días naturales usados para los costes diarios. Los huecos no añaden consumo, pero los días intermedios entre la primera y última fecha registrada sí cuentan para esos costes fijos.

El motor también valida sus argumentos aunque se invoque sin pasar por la interfaz: rechaza consumos o parámetros nulos/negativos, listas vacías y fechas ausentes, y falla claramente si falta un precio PVPC para una hora registrada.

Los cálculos monetarios usan `BigDecimal` y `RoundingMode.HALF_UP`, con redondeo por concepto a céntimos antes de calcular la suma total. El desglose de consola lo indica explícitamente. Los valores predeterminados son:

- Potencia: introducida por consola.
- Precio de potencia: 0,078 €/kW/día.
- Alquiler del contador: 0,027 €/día.
- Impuesto eléctrico: 5,1127 %.
- IVA: 21 %.

El resultado no contempla otros conceptos, descuentos ni cambios legales posteriores.

## Manejo de excepciones

El proyecto usa excepciones específicas según la responsabilidad:

- `CsvValidationException`: datos, fechas, duplicados y consumos inválidos.
- `CsvFileException`: archivo CSV no encontrado, denegado o no legible.
- `EsiosConfigurationException`: falta o ausencia válida de `ESIOS_API_TOKEN`.
- `EsiosApiException`: errores HTTP, timeout, interrupción o respuesta inválida de ESIOS.
- `InvoiceCalculationException`: datos insuficientes para el motor de cálculo.

Los errores incluyen contexto y, cuando corresponde, el número de línea del CSV. No se utilizan bloques `catch (Exception)` ni `catch (RuntimeException)` para ocultar fallos.

## Archivos de prueba

`GeneradorCSV` crea:

- `agosto_2026.csv` y `caso_mes_completo.csv`: mes completo.
- `caso_mes_incompleto.csv`: periodo parcial desde el 5 de agosto.
- `caso_huecos_entre_horas.csv`: horas omitidas dentro del mismo día.
- `caso_huecos_entre_dias.csv`: varios días sin registros.
- `caso_un_registro.csv`: único registro horario.
- `consumo-ejemplo-enero-2026.csv`: ejemplo de enero con separador coma.
