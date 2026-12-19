# Calculadora de factura eléctrica

Aplicación Java que calcula una estimación de la factura eléctrica a partir del consumo horario de un CSV y de los precios PVPC consultados en ESIOS.

## Requisitos

- JDK 17 o posterior.
- Conexión a Internet para consultar los precios en ESIOS.
- Un token personal de la API de ESIOS, que se puede solicitar en [esios.ree.es/es/token](https://www.esios.ree.es/es/token).

La aplicación consulta el indicador PVPC 1001 para la zona peninsular. Envía el token a la API mediante la cabecera `x-api-key`; no utiliza la contraseña de la cuenta.
`Main` obtiene el token de `ESIOS_API_TOKEN`; actualmente no lo acepta como argumento de línea de comandos.

## Configurar el token en Windows

En PowerShell, configura la variable antes de ejecutar la aplicación:

```powershell
$env:ESIOS_API_TOKEN = "PEGA_AQUI_TU_TOKEN"
```

La variable estará disponible para los programas que se inicien desde esa misma ventana y se perderá al cerrarla. Para comprobar que está configurada sin mostrar el token:

```powershell
if ($env:ESIOS_API_TOKEN) { "Token configurado" } else { "Falta el token" }
```

También se puede guardar para el usuario de Windows:

```powershell
[Environment]::SetEnvironmentVariable("ESIOS_API_TOKEN", "PEGA_AQUI_TU_TOKEN", "User")
```

Después hay que abrir una nueva consola o reiniciar IntelliJ para que reciba la variable. En IntelliJ también se puede añadir `ESIOS_API_TOKEN=tu_token` en **Run → Edit Configurations → Environment variables**. No guardes el token en el código ni lo subas al repositorio.

## Compilar y ejecutar desde PowerShell

Ejecuta estos comandos desde la carpeta del proyecto:

```powershell
$sources = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac --release 17 -d out $sources
java -cp out GeneradorCSV
java -cp out Main
java -cp out test.InvoiceCalculatorTest
java -cp out test.CsvConsumptionParserTest
```

`GeneradorCSV` crea los siguientes ficheros en la carpeta actual:

- `agosto_2026.csv` y `caso_mes_completo.csv`: mes completo.
- `caso_mes_incompleto.csv`: periodo parcial que empieza el 5 de agosto a las 07:00.
- `caso_huecos_entre_horas.csv`: horas omitidas dentro del mismo día.
- `caso_huecos_entre_dias.csv`: varios días sin registros.
- `caso_un_registro.csv`: un único registro.
- `consumo-ejemplo-enero-2026.csv`: ejemplo de consumo de enero con separador coma.

En IntelliJ, configura `GeneradorCSV` o `Main` como clase principal y verifica que el directorio de trabajo sea la carpeta del proyecto. Para `Main`, configura también `ESIOS_API_TOKEN` en la configuración de ejecución.

## Entrada CSV

Se admiten punto y coma, coma o espacios como separador de columnas. Ejemplos:

```text
fecha-hora;consumo_kWh
2026-08-05T07:00+02:00;0,555
2026-08-05T08:00+02:00,0.555
2026-08-05T09:00+02:00 0.555
```

La fecha debe incluir una zona horaria o un desplazamiento UTC. El consumo debe ser un número no negativo y cada registro debe corresponder al inicio de una hora. Con separador coma, la coma decimal del consumo también se admite en la segunda columna (por ejemplo, `fecha-hora,0,555`). Al iniciar `Main`, indica el año y el mes, la ruta del CSV y la potencia contratada. También pregunta el precio de potencia, el impuesto eléctrico, el alquiler del contador y el IVA. Para cada uno de esos parámetros, pulsa Intro o escribe solo espacios para usar el valor predeterminado que se muestra entre paréntesis. Los precios PVPC se obtienen de ESIOS y no se solicitan por consola.

Se admiten periodos parciales y huecos entre registros. El cálculo de energía solo incluye las filas presentes en el CSV; no interpreta los huecos como consumo cero medido. El fichero no puede estar vacío, contener fechas duplicadas ni incluir fechas fuera del año y mes seleccionados. Los costes diarios se aplican a los días de calendario entre la primera y la última fecha del fichero, ambas inclusive.

## Cálculo

Para cada fila, la aplicación combina el consumo del CSV con el precio horario de ESIOS. Calcula el término de energía, el promedio ponderado, las tres horas más caras y más baratas, y una estimación del total. Estos son los valores predeterminados; se pueden cambiar en consola:

- Precio de potencia predeterminado: 0,078 €/kW/día.
- Alquiler del contador: 0,027 €/día.
- Impuesto eléctrico: 5,1127 %.
- IVA: 21 %.

El informe muestra el inicio y el periodo de los datos utilizados. El desglose de la factura presenta los conceptos y sus importes en columnas alineadas, junto con los valores aplicados para potencia, impuestos, alquiler e IVA. El resultado es una estimación y no contempla otros conceptos, descuentos ni posibles cambios en los impuestos o tarifas.
