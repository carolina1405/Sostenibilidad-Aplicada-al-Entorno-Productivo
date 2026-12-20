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
java -cp out test.AdvancedInvoiceCalculatorTest
java -cp out MainConsoleAdvancedTest
```

`GeneradorCSV` y las pruebas son independientes de ESIOS. `Main` requiere un token válido y conexión de red.

### Opciones de consola

`Main` permite elegir entre periodo observado o mes completo y entre configuración simple o avanzada. La configuración simple conserva un único periodo de potencia y los valores predeterminados. La avanzada permite activar P1/P2/P3 y configurar su potencia y precio diario; además permite configurar el mínimo IEE, la base fiscal de cada concepto, cargos o descuentos, la política ante cobertura incompleta y el redondeo de bases.

El mínimo IEE introducido se aplica a todo el consumo de la solicitud. Configúralo solo si resulta aplicable al suministro y periodo facturado. La configuración avanzada de periodos no infiere calendarios horarios ni festivos: usa los tramos y precios proporcionados.

## Estructura del proyecto

- `Main`: punto de entrada y flujo interactivo de consola; permite configuración simple o avanzada.
- `GeneradorCSV`: genera escenarios horarios de prueba.
- `model`: periodos de facturación, lecturas, precios, tramos de potencia, cargos, régimen fiscal y resultados inmutables (records Java 17).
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

Al ejecutar `Main`, se elige entre calcular las fechas observadas del CSV o el mes natural completo. En modo observado, los costes diarios se aplican desde la primera hasta la última fecha registrada, inclusive. En modo mes completo, los costes fijos cubren el mes entero. La cobertura se compara con las horas reales del periodo, incluyendo el cambio de hora; la cobertura incompleta se muestra como advertencia y no se extrapola consumo. El modo de cálculo estricto puede rechazar periodos incompletos.

Los huecos horarios o diarios no se rellenan con consumo cero. Los costes fijos sí incluyen los días naturales del periodo facturado, aunque no haya lecturas en todos ellos. Un precio PVPC ausente para una hora con consumo provoca un error; no se interpola.

El motor valida sus argumentos aunque se invoque fuera de la consola: rechaza consumos o parámetros nulos/negativos, fechas fuera del periodo, duplicados y listas vacías. Los precios PVPC negativos se conservan si los proporciona ESIOS.

El cálculo avanzado recibe un `InvoiceRequest` y devuelve un `InvoiceResult`. `BillingPeriod` separa el periodo facturado de la cobertura del CSV; `PowerTariff` admite periodos `SINGLE`, `P1`, `P2` y `P3`; `TaxRegime` permite configurar tipos, un mínimo del impuesto eléctrico cuando sea aplicable y el tratamiento fiscal de energía y potencia; `AdditionalCharge` permite añadir importes con tratamiento fiscal configurable. `TaxTreatment` define si cada concepto entra en la base del impuesto eléctrico y/o del IVA. Configurar el mínimo por MWh implica que es aplicable a todo el consumo de la solicitud; debe dejarse vacío si no corresponde. La asignación horaria de periodos tarifarios debe configurarse según el contrato y calendario aplicables.

Los importes usan `BigDecimal` y `RoundingMode.HALF_UP`, con escala monetaria de 2 decimales. `RoundingPolicy` permite calcular bases fiscales con importes sin redondear o con líneas previamente redondeadas. Las líneas mostradas se redondean a céntimos y el total suma esas líneas, de modo que el desglose concilia. La firma simple previa de `InvoiceCalculator.calculate(...)` se conserva como adaptador de un periodo.

Los valores predeterminados de la interfaz son:

- Potencia: introducida por consola.
- Precio de potencia: 0,078 €/kW/día.
- Alquiler del contador: 0,027 €/día.
- Impuesto eléctrico: 5,1127 %.
- IVA: 21 %.

El resultado no contempla otros conceptos, descuentos ni cambios legales posteriores.

### Limitaciones de la estimación

El resultado es informativo, no una factura ni una liquidación fiscal. No modela automáticamente festivos/calendarios de periodos, condiciones específicas del contrato, bono social, excesos de potencia, descuentos ni todos los posibles cargos. Los tipos fiscales y la eventual aplicación del mínimo del impuesto eléctrico deben verificarse para el uso y las fechas facturadas; el valor predeterminado no garantiza vigencia legal.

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
