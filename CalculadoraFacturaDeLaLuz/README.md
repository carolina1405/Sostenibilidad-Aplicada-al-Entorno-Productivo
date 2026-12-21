# Calculadora de factura eléctrica

Aplicación Java 21 para estimar una factura eléctrica con consumos horarios CSV y precios horarios PVPC de ESIOS (indicador 1001 por defecto). Admite periodos de potencia P1/P2/P3, fiscalidad configurable, cobertura parcial y exportación de auditoría.

> **Estado regulatorio:** el catálogo verificado `resources/config/verified-pvpc-rules.properties` está vacío porque faltan valores oficiales completos y sus fuentes por campo. Por tanto, el **modo real está bloqueado**. Los valores históricos solo están en `example-pvpc-rules.properties` y requieren escoger el modo de estimación y confirmar su uso.

## Requisitos y token

- JDK 21 o posterior.
- Conexión a Internet para consultar ESIOS.
- Token personal de ESIOS, configurado solo en la variable de entorno `ESIOS_API_TOKEN`. Nunca se acepta como argumento ni se escribe en la auditoría.

En PowerShell:

```powershell
$env:ESIOS_API_TOKEN = "TU_TOKEN_AQUI"
if ($env:ESIOS_API_TOKEN) { "Token configurado" } else { "Falta el token" }
```

## Compilación, ejecución y generación de datos

Las clases fuente residen en `src/<paquete>/*.java`; los `.class` se generan en `out/`.

Desde la carpeta del proyecto:

```powershell
# Configurar el token de ESIOS (necesario al consultar precios, no para pruebas)
$env:ESIOS_API_TOKEN = "TU_TOKEN_AQUI"

$sources = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }

# Compilar
javac -encoding UTF-8 --release 21 -d out $sources

# Generar datos CSV de prueba
java -cp out GeneradorCSV

# Ejecutar la aplicación interactiva; selecciona modo real o estimación
java -cp out Main

# Ejecutar las pruebas locales
java -cp out test.CsvConsumptionParserTest
java -cp out test.CsvGeneratedFixturesTest
java -cp out test.CsvPathResolutionTest
java -cp out test.EsiosResponseParserTest
java -cp out test.ConsoleFormatterTest
java -cp out test.InvoiceCalculatorTest
java -cp out test.AdvancedInvoiceCalculatorTest
java -cp out test.MainConsoleAdvancedTest
java -cp out test.RuleCatalogTest
java -cp out test.MainNonInteractiveTest
```

`GeneradorCSV` y las pruebas funcionan sin token ni red. `Main` consulta ESIOS en tramos y requiere un token válido.

`GeneradorCSV` guarda los fixtures por defecto en la carpeta `ejemplos` del directorio de trabajo. También admite un directorio de salida personalizado:

```powershell
java -cp out GeneradorCSV
java -cp out GeneradorCSV .\fixtures
```

Genera casos válidos de mes completo/parcial, huecos, registro único, BOM y comentarios, separadores y decimales mixtos, encabezado invertido y días DST de 23/25 horas. También crea archivos `caso_error_*.csv` para entradas vacías, cabeceras/filas no soportadas, fecha o zona inválida, cuarto horario, consumo inválido/negativo, periodo incorrecto y marcas duplicadas. `test.CsvGeneratedFixturesTest` genera los casos dentro de una carpeta temporal `ejemplos` y verifica que el parser acepte los válidos y rechace los inválidos. Es una cobertura representativa de los formatos y validaciones implementados, no de toda entrada CSV malformada imaginable.

### Modo interactivo y modo no interactivo

El flujo interactivo ofrece como modo sencillo la configuración de potencia P1/P2 2.0TD, un periodo observado o mes completo y valores fiscales desde el catálogo. El modo avanzado permite P1/P2/P3, ajustes fiscales, mínimo IEE introducido explícitamente, cargos/descuentos, política de cobertura y redondeo. El menú de territorio solo muestra los territorios con una regla disponible para la fecha y tarifa elegidas; nunca sustituye un territorio no disponible por otro. Si se selecciona modo real y el catálogo verificado está vacío, la aplicación lo informa al inicio y ofrece continuar como estimación. El cambio requiere confirmación y, más adelante, también se debe confirmar el uso de las reglas no verificadas; si se rechaza, el cálculo se cancela.

La elección del periodo define los días facturados para conceptos diarios y las horas esperadas de cobertura; no completa el consumo. **Periodo observado** usa desde la fecha local de la primera lectura hasta la fecha local de la última, ambas incluidas, por lo que factura días naturales completos y no horas exactas. Es adecuado si esos límites coinciden con el periodo real de la factura. No se puede asumir que sea así solo porque sean los límites del CSV: si faltan lecturas al principio o al final de una factura mensual, se contarían menos días de potencia y contador. **Mes completo** sirve cuando la factura cubre el mes natural, incluso si el CSV no contiene todas sus lecturas; el término de energía seguirá sumando solo las lecturas presentes y la cobertura avisará o rechazará los huecos según la política elegida. Si conoces un periodo de facturación parcial exacto, usa esas fechas en el CLI (`--start-date` y `--end-date`) en vez de deducirlo de la cobertura del CSV.

También se puede ejecutar por argumentos, sin preguntas. El modo predeterminado es `real`; el modo no interactivo no cambia automáticamente a estimación y falla de forma explícita si no encuentra reglas verificadas. Para cálculos de demostración hay que elegir `estimate`:

```powershell
java -cp out Main `
  --mode estimate `
  --file .\ejemplos\agosto_2026.csv `
  --start-date 2026-08-01 --end-date 2026-08-31 `
  --power-p1 4.5 --power-p2 4.5 `
  --confirm-unverified-rules `
  --audit-json informes\agosto --audit-csv informes\agosto
```

Las opciones `--audit-json` y `--audit-csv` reciben únicamente directorios, no nombres ni rutas de archivo. Se guardan con los nombres predeterminados `auditoria-factura.json` y `auditoria-factura.csv`; si el directorio o alguno de sus directorios intermedios no existe, se crea. Para no sobrescribir informes, si el nombre ya existe se añade un sufijo antes de la extensión: `auditoria-factura (1).json`, luego `(2)` y así sucesivamente; JSON y CSV se numeran por separado. Las rutas relativas se resuelven desde el directorio de trabajo actual; una ruta absoluta debe escribirse explícitamente desde la raíz correspondiente. En modo interactivo se solicita por separado solo el directorio de cada formato.

Como alternativa a `--start-date` y `--end-date` se puede indicar `--year 2026 --month 8`. `--period-mode` acepta `month`, `exact` u `observed`: `month` y `exact` facturan los límites solicitados (con `--year`/`--month`, los del mes natural), mientras que `observed` calcula los días desde la primera hasta la última fecha con lecturas. Las fechas son fechas locales completas (no horas arbitrarias). Para otros valores se admiten, entre otros, `--rate-p1`, `--rate-p2`, `--power-p3`, `--rate-p3`, `--iee`, `--vat`, `--meter`, `--iee-minimum-eur-mwh`, `--territory`, `--tariff`, `--rules`, `--coverage`, `--rounding`, `--esios-indicator-id`, `--esios-geo-id` y `--esios-zone`. Ejecuta `java -cp out Main --help` para ver la sintaxis.

El modo no interactivo admite `--mode real|estimate`; si se omite, usa `real`. Las reglas no verificadas solo se cargan en `estimate` y requieren `--confirm-unverified-rules`. Una regla real necesita estar marcada como verificada, incluir fuentes oficiales/contractuales estructuradas por campo y definir el tratamiento fiscal. El modo real rechaza las reglas incompletas, los cambios manuales de valores regulatorios y las reglas no verificadas.

La consola lee y escribe en UTF-8. Compila siempre con `javac -encoding UTF-8 --release 21` para que los literales con acentos y símbolos se interpreten correctamente; el terminal usado también debe admitir UTF-8.

El mínimo IEE tiene aplicabilidad `NOT_APPLICABLE`, `CONDITIONAL` o `UNKNOWN`. No se añade automáticamente si la elegibilidad no está determinada; los casos condicionales requieren confirmación interactiva o `--confirm-iee-minimum-applicability`. La calculadora rechaza aplicar un mínimo sin esa confirmación.

## Reglas, precios y fiscalidad

El catálogo real predeterminado es `resources/config/verified-pvpc-rules.properties`. Actualmente contiene `rule.count=0`; no se asigna ningún valor regulatorio sin respaldo comprobable. El catálogo de demostración `resources/config/example-pvpc-rules.properties` incluye PENINSULA, CANARY_ISLANDS, BALEARES, CEUTA y MELILLA para 2.0TD, únicamente en modo `estimate`. Usa el tipo general de IEE publicado por la AEAT (5,11269632 %), pero no modela la reducción temporal aplicable del 22 de marzo al 31 de mayo de 2026. Los valores canarios y de Ceuta/Melilla (IGIC 7 % e IPSI 4 %) siguen siendo aproximaciones generales, no tipos del suministro eléctrico confirmados.

El respaldo de los ejemplos es desigual: **no todos sus datos proceden de fuentes recientes ni están comprobados para una factura eléctrica**. Los campos `verified=false` indican que la regla completa no está verificada aunque algunos componentes sí tengan fuentes oficiales. Los peajes y cargos de potencia 2.0TD son valores oficiales de 2026, pero solo componentes regulados; P3 repite P2 por el esquema común y no representa un tercer periodo de potencia 2.0TD. El alquiler se basa en una referencia oficial de 2008, sin confirmación de vigencia. El IEE usa el tipo general publicado por la AEAT, pero las reglas anuales no modelan la excepción temporal ni sus condiciones.

El formato `.properties` de una regla verificada define versión, vigencia, territorio, tarifa, potencia, IEE y aplicabilidad del mínimo, IVA/IGIC/IPSI, alquiler, geo/indicador/zona ESIOS y tratamiento tributario. Las fuentes se registran como `rule.N.source.count` y `rule.N.source.K.{field,type,reference,url,publicationDate,consultedDate,note}`. Se exige una fuente adecuada para cada campo crítico, con tipo BOE/CNMC/REE/CONTRACT/INVOICE, referencia, URL, fecha de consulta y nota. Las fuentes BOE/CNMC/REE requieren también fecha de publicación. Puede cargarse un catálogo propio mediante `--rules`; en modo real no basta con escribir `verified=true`: el cargador comprueba campos, aplicabilidad y fuentes.

Los tipos de impuesto indirecto se identifican por territorio: IVA para Península/Baleares, IGIC para Canarias e IPSI para Ceuta y Melilla. No hay reglas verificadas cargadas. Las reglas no verificadas de ejemplo tienen entradas separadas para Ceuta y Melilla; la categoría heredada `CEUTA_MELILLA` se conserva solo para compatibilidad. Los precios de energía permanecen horarios según ESIOS; P1/P2/P3 se usan para potencia, no para asignar horas de energía.

La respuesta del indicador PVPC de la API oficial ESIOS confirmó estos geoIds el 2026-12-20: `8741` Península, `8742` Canarias, `8743` Baleares, `8744` Ceuta y `8745` Melilla. Esta verificación cubre la correspondencia geoId/zona, no las tarifas ni la fiscalidad de las reglas ilustrativas.

Si un periodo cruza un cambio de vigencia, se rechaza con un error explícito; no se mezclan reglas ni se prorratean silenciosamente. El cálculo de cruces por subperiodos requiere datos normativos completos para cada tramo y queda pendiente.

Fuentes oficiales identificadas para 2026:

- La [Resolución CNMC de peajes 2026](https://www.boe.es/buscar/doc.php?id=BOE-A-2025-26348), anexo I, publica para 2.0TD los términos de potencia P1/P2: 23,324952 y 0,443770 €/kW año.
- La [Orden TED/1524/2025 de cargos](https://www.boe.es/buscar/doc.php?id=BOE-A-2025-26705), segmento 1, publica P1/P2: 4,379461 y 0,281653 €/kW año.
- El catálogo de ejemplo convierte la suma de esos peajes y cargos a 0,07590250 €/kW/día (P1) y 0,00198746 €/kW/día (P2), usando 365 días. Son solo componentes regulados: no incluyen el coste fijo de comercialización del PVPC y no representan el término total de potencia facturado.
- La [Orden ITC/3860/2007](https://www.boe.es/buscar/doc.php?id=BOE-A-2007-22458), anexo II, recoge 0,81 €/mes para contador electrónico doméstico con discriminación horaria y telegestión en su tabla de 2008. El ejemplo lo convierte a 0,02663014 €/día, pero no se ha verificado que siga vigente ni que aplique al contador concreto.
- La [Ley 37/1992 del IVA](https://www.boe.es/buscar/act.php?id=BOE-A-1992-28740), la [Ley 38/1992 de Impuestos Especiales](https://www.boe.es/buscar/act.php?id=BOE-A-1992-28741) y la [información de tipos del IEE de la AEAT](https://sede.agenciatributaria.gob.es/Sede/impuestos-especiales-medioambientales/impuesto-especial-sobre-electricidad/liquidacion-pago-impuesto/tipo-impositivo.html) documentan el marco fiscal. El [RDL 7/2026](https://www.boe.es/buscar/doc.php?id=BOE-A-2026-6544) y el [RDL 18/2026](https://www.boe.es/buscar/doc.php?id=BOE-A-2026-14112) introducen medidas temporales; el tipo aplicable debe seleccionarse según fecha y condiciones legales.
- La AEAT indica un tipo general de IEE del 5,11269632 % y una reducción temporal al 0,5 % para hechos imponibles del 22 de marzo al 31 de mayo de 2026. El ejemplo usa el tipo general y no modela la excepción ni sus condiciones; por tanto, no es exacto para ese intervalo.
- La [documentación oficial de la API ESIOS](https://api.esios.ree.es/) documenta los filtros `geo_ids`. Los cinco geoIds anteriores se confirmaron en una respuesta del [indicador 1001](https://api.esios.ree.es/indicators/1001) consultada el 2026-12-20.

El 21 % es el tipo general del IVA publicado por la AEAT, pero no se modelan todas las posibles medidas temporales ni condiciones particulares. IGIC 7 % e IPSI 4 % son aproximaciones generales: no se ha confirmado que sean los tipos aplicables al suministro eléctrico de cada territorio, y la evidencia local para Melilla es limitada. El mínimo IEE queda vacío y su aplicabilidad como desconocida; el tratamiento fiscal por concepto también requiere confirmación para cada suministro.

Por tanto, las fuentes disponibles **no completan reglas utilizables como tarifas reales**: los valores de peajes/cargos no justifican por sí solos el precio diario completo que espera `power.p1/p2`; el alquiler es histórico y no está confirmado como vigente; y la fiscalidad y el tratamiento por concepto no están comprobados para todos los territorios y fechas. La comprobación de los geoIds acredita únicamente la correspondencia zona/ESIOS. Aunque estos datos aproximan algunos componentes, las reglas de ejemplo no deben copiarse a reglas reales. El catálogo real sigue vacío y el modo real bloqueado hasta aportar evidencia suficiente para todos los campos.

## CSV de consumos

Se admiten separadores `;`, `,` o espacios, con encabezados comunes de fecha y consumo:

```text
fecha-hora;consumo_kWh
2026-08-05T07:00:00+02:00;0,555
2026-08-05T08:00:00+02:00,0.555
2026-08-05T09:00:00+02:00 0.555
```

Se aceptan puntos o comas decimales, BOM UTF-8 y las dos columnas en orden inverso si hay encabezado reconocible. Las fechas deben incluir zona/desplazamiento ISO-8601 y corresponder al inicio de una hora. Los datos cuarto-horarios se rechazan explícitamente. También se rechazan registros vacíos, duplicados, negativos y fuera del periodo seleccionado. La hora repetida de otoño se distingue mediante su desplazamiento UTC.

Las horas omitidas no se consideran consumo cero ni se extrapolan. La cobertura informa de horas esperadas/registradas y advierte del efecto en energía y costes fijos; `--coverage strict` rechaza la cobertura incompleta.

`CsvConsumptionParser.resolveCsvPath` permite omitir la extensión `.csv`, conserva extensiones existentes (sin distinguir mayúsculas) y admite rutas entre comillas.

## Cálculo y redondeo

- Energía: suma de `kWh medidos × €/kWh PVPC` solo para filas presentes.
- Potencia y alquiler: tarifa diaria × potencia (si corresponde) × días calendario facturados.
- Impuestos: bases por concepto configurables con `TaxTreatment` y `TaxRegime`; el mínimo IEE opcional no se aplica automáticamente.
- Importes mostrados por línea y total: `BigDecimal`, escala de 2 decimales y `HALF_UP`. El total suma líneas redondeadas. `RoundingPolicy` permite formar las bases fiscales con conceptos redondeados o con valores sin redondear.
- El calendario horario respeta días de 23/25 horas. No se inventan consumos para huecos ni lecturas faltantes.

El resultado es una **estimación informativa**, no una factura ni liquidación fiscal. Puede no incluir alquileres/servicios contractuales distintos, excesos de potencia, bono social, autoconsumo, descuentos, particularidades del contrato o cambios temporales de impuestos y cargos.

## Salida y auditoría

La consola distingue `REAL VERIFICADO` de `ESTIMACIÓN/NO VERIFICADA`. En modo interactivo se solicita por separado el directorio de la auditoría JSON y CSV; dejar una respuesta vacía omite solo ese formato. No se indica un nombre de archivo: se usan `auditoria-factura.json` y `auditoria-factura.csv`, añadiendo `(1)`, `(2)`, etc. antes de la extensión si ya existen. Se crean los directorios intermedios que falten. JSON y CSV registran modo, periodo, inputs no secretos, fuentes estructuradas, zona y rango ESIOS, cobertura, precios horarios usados, líneas brutas/redondeadas, bases fiscales, política de redondeo, total y advertencias. Se excluyen token y campos de entrada con nombres de secreto.

No se incluyen golden tests activos de facturas reales porque no se han proporcionado facturas anonimizadas con desglose verificable. `src/test/resources/golden/README.md` especifica los datos que debe aportar el usuario. Los tests sintéticos no demuestran concordancia con facturas comerciales.

## Estructura

- `Main`: entrada interactiva y CLI.
- `config`: carga y selección de reglas versionadas.
- `model`: lecturas, periodo, tarifa, régimen fiscal, metadatos y resultados.
- `parser`: lectura y validación de CSV.
- `client`: cliente ESIOS configurable y parser estructural de respuesta JSON.
- `service`: cálculo de factura.
- `audit`: exportación JSON/CSV.
- `console`: presentación de resultados.
- `test`: pruebas locales ejecutables.
