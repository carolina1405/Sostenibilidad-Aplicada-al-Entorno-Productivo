package audit;

import model.InvoiceLineItem;
import model.InvoiceMetadata;
import model.InvoiceResult;
import model.RuleSource;

import java.io.BufferedWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class InvoiceAuditExporter {
    private static final DateTimeFormatter HOUR_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);

    public Path writeJson(InvoiceResult result, Path destination) throws IOException {
        InvoiceMetadata metadata = result.metadata();
        NewAuditFile auditFile = createNewAuditFile(destination);
        try (auditFile) {
            BufferedWriter writer = auditFile.writer();
            writer.write("{\n");
            field(writer, "modoCalculo", metadata.calculationMode(), true, true);
            writer.write("  \"periodoFacturado\": {\n");
            field(writer, "desde", result.billingPeriod().startDateInclusive().toString(), true, false);
            field(writer, "hasta", result.billingPeriod().endDateInclusive().toString(), true, false);
            field(writer, "dias", Long.toString(result.billingPeriod().billableDays()), false, false);
            writer.write("  },\n");
            field(writer, "territorio", metadata.territory(), true, true);
            field(writer, "tarifa", metadata.tariff(), true, true);
            writer.write("  \"pvpc\": {\n");
            field(writer, "indicador", Integer.toString(metadata.esiosIndicatorId()), false, false);
            field(writer, "geoId", Integer.toString(metadata.esiosGeoId()), false, false);
            field(writer, "zona", metadata.esiosZoneName(), true, false);
            field(writer, "rangoConsultadoInicio", instant(metadata.esiosRangeStart(),
                    result.billingPeriod().zone()), true, false);
            field(writer, "rangoConsultadoFin", instant(metadata.esiosRangeEnd(),
                    result.billingPeriod().zone()), true, false);
            writer.write("  },\n");
            writer.write("  \"reglas\": {\n");
            field(writer, "version", metadata.rulesVersion(), true, false);
            field(writer, "verificadas", Boolean.toString(metadata.rulesVerified()), false, false);
            field(writer, "tipoImpuestoIndirecto", metadata.indirectTaxName(), true, false);
            field(writer, "aplicabilidadMinimoIEE", metadata.minimumTaxApplicability(), true, false);
            field(writer, "condicionMinimoIEE", metadata.minimumTaxCondition(), true, false);
            writer.write("    \"fuentes\": [\n");
            for (int i = 0; i < metadata.structuredRuleSources().size(); i++) {
                RuleSource source = metadata.structuredRuleSources().get(i);
                writer.write("      {\"campo\": " + json(source.field())
                        + ", \"tipo\": " + json(source.type())
                        + ", \"referencia\": " + json(source.reference())
                        + ", \"url\": " + json(source.url())
                        + ", \"publicacion\": " + json(source.publicationDate())
                        + ", \"consulta\": " + json(source.consultedDate())
                        + ", \"nota\": " + json(source.note()) + "}");
                writer.write(i + 1 == metadata.structuredRuleSources().size() ? "\n" : ",\n");
            }
            writer.write("    ],\n");
            writer.write("    \"notasFuente\": ");
            writeStringArray(writer, metadata.ruleSources());
            writer.write("\n  },\n");
            writer.write("  \"consumo\": {\n");
            field(writer, "totalKWh", result.totalConsumption().toPlainString(), true, false);
            field(writer, "lecturasRegistradas", Long.toString(result.registeredHourlyReadings()), false, false);
            field(writer, "horasEsperadas", Long.toString(result.expectedHourlyReadings()), false, false);
            field(writer, "precioMedioPonderadoEurKWh", result.weightedAverage()
                    .map(BigDecimal::toPlainString).orElse(""), true, false);
            writer.write("    \"preciosHorariosUsados\": [\n");
            for (int i = 0; i < result.hourlyRecords().size(); i++) {
                var hour = result.hourlyRecords().get(i);
                writer.write("      {\"instante\": " + json(instant(hour.timestamp(),
                        result.billingPeriod().zone()))
                        + ", \"consumoKWh\": " + json(hour.consumption().toPlainString())
                        + ", \"precioEurKWh\": " + json(hour.price().toPlainString())
                        + ", \"costeBrutoEur\": "
                        + json(hour.consumption().multiply(hour.price()).toPlainString()) + "}");
                writer.write(i + 1 == result.hourlyRecords().size() ? "\n" : ",\n");
            }
            writer.write("    ]\n  },\n");
            writer.write("  \"entradas\": {\n");
            writeStringMap(writer, metadata.inputs());
            writer.write("\n  },\n");
            writer.write("  \"desglose\": [\n");
            for (int i = 0; i < result.lines().size(); i++) {
                InvoiceLineItem line = result.lines().get(i);
                writer.write("    {\"concepto\": " + json(line.description())
                        + ", \"importeBrutoEur\": " + json(line.rawAmount().toPlainString())
                        + ", \"importeRedondeadoEur\": " + json(line.amount().toPlainString()) + "}");
                writer.write(i + 1 == result.lines().size() ? "\n" : ",\n");
            }
            writer.write("  ],\n");
            field(writer, "baseImpuestoElectricoEur",
                    result.electricityTaxBase().toPlainString(), true, true);
            field(writer, "base" + metadata.indirectTaxName() + "Eur",
                    result.vatBase().toPlainString(), true, true);
            field(writer, "politicaRedondeo", result.roundingPolicy().name(), true, true);
            field(writer, "totalEur", result.totalBill().toPlainString(), true, true);
            writer.write("  \"advertencias\": ");
            writeStringArray(writer, result.warnings());
            writer.write("\n}\n");
        }
        return auditFile.path();
    }

    public Path writeCsv(InvoiceResult result, Path destination) throws IOException {
        InvoiceMetadata metadata = result.metadata();
        NewAuditFile auditFile = createNewAuditFile(destination);
        try (auditFile) {
            BufferedWriter writer = auditFile.writer();
            writer.write("seccion;campo;valor;importe_bruto_eur;importe_redondeado_eur\n");
            csvRow(writer, "cálculo", "modo", metadata.calculationMode(), "", "");
            csvRow(writer, "periodo", "desde", result.billingPeriod().startDateInclusive().toString(), "", "");
            csvRow(writer, "periodo", "hasta", result.billingPeriod().endDateInclusive().toString(), "", "");
            csvRow(writer, "periodo", "días", Long.toString(result.billingPeriod().billableDays()), "", "");
            csvRow(writer, "territorio", "territorio", metadata.territory(), "", "");
            csvRow(writer, "tarifa", "tarifa", metadata.tariff(), "", "");
            csvRow(writer, "PVPC", "indicador", Integer.toString(metadata.esiosIndicatorId()), "", "");
            csvRow(writer, "PVPC", "geo_id", Integer.toString(metadata.esiosGeoId()), "", "");
            csvRow(writer, "PVPC", "zona", metadata.esiosZoneName(), "", "");
            csvRow(writer, "PVPC", "inicio consultado",
                    instant(metadata.esiosRangeStart(), result.billingPeriod().zone()), "", "");
            csvRow(writer, "PVPC", "fin consultado",
                    instant(metadata.esiosRangeEnd(), result.billingPeriod().zone()), "", "");
            csvRow(writer, "reglas", "versión", metadata.rulesVersion(), "", "");
            csvRow(writer, "reglas", "verificadas", Boolean.toString(metadata.rulesVerified()), "", "");
            csvRow(writer, "reglas", "tipo impuesto indirecto", metadata.indirectTaxName(), "", "");
            csvRow(writer, "reglas", "aplicabilidad mínimo IEE",
                    metadata.minimumTaxApplicability(), "", "");
            csvRow(writer, "reglas", "condición mínimo IEE", metadata.minimumTaxCondition(), "", "");
            for (RuleSource source : metadata.structuredRuleSources()) {
                csvRow(writer, "fuente", source.field(),
                        source.type() + " | " + source.reference() + " | " + source.url()
                                + " | publicación " + source.publicationDate()
                                + " | consulta " + source.consultedDate() + " | " + source.note(),
                        "", "");
            }
            for (String source : metadata.ruleSources()) {
                csvRow(writer, "fuente", "nota", source, "", "");
            }
            csvRow(writer, "consumo", "total_kWh", result.totalConsumption().toPlainString(), "", "");
            csvRow(writer, "cobertura", "lecturas registradas",
                    Long.toString(result.registeredHourlyReadings()), "", "");
            csvRow(writer, "cobertura", "horas esperadas",
                    Long.toString(result.expectedHourlyReadings()), "", "");
            csvRow(writer, "consumo", "precio medio ponderado €/kWh",
                    result.weightedAverage().map(BigDecimal::toPlainString).orElse(""), "", "");
            for (var hour : result.hourlyRecords()) {
                csvRow(writer, "hora", instant(hour.timestamp(), result.billingPeriod().zone()),
                        "consumo_kWh=" + hour.consumption().toPlainString()
                                + ";precio_EUR_kWh=" + hour.price().toPlainString(),
                        hour.consumption().multiply(hour.price()).toPlainString(), "");
            }
            for (Map.Entry<String, String> input : metadata.inputs().entrySet()) {
                if (!isSensitiveKey(input.getKey())) {
                    csvRow(writer, "entrada", input.getKey(), input.getValue(), "", "");
                }
            }

            for (InvoiceLineItem line : result.lines()) {
                csvRow(writer, "desglose", line.description(), "",
                        line.rawAmount().toPlainString(), line.amount().toPlainString());
            }
            csvRow(writer, "impuestos", "base impuesto eléctrico",
                    result.electricityTaxBase().toPlainString(), "", "");
            csvRow(writer, "impuestos", "base " + metadata.indirectTaxName(),
                    result.vatBase().toPlainString(), "", "");
            csvRow(writer, "redondeo", "política", result.roundingPolicy().name(), "", "");
            csvRow(writer, "total", "total_eur", result.totalBill().toPlainString(), "", "");
            for (String warning : result.warnings()) {
                csvRow(writer, "advertencia", "aviso", warning, "", "");
            }
        }
        return auditFile.path();
    }

    private static NewAuditFile createNewAuditFile(Path destination) throws IOException {
        if (destination.getFileName() == null) {
            throw new IOException("la ruta de auditoría debe incluir un nombre de archivo.");
        }
        Path parent = destination.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String fileName = destination.getFileName().toString();
        int extensionIndex = fileName.lastIndexOf('.');
        String baseName = extensionIndex > 0 ? fileName.substring(0, extensionIndex) : fileName;
        String extension = extensionIndex > 0 ? fileName.substring(extensionIndex) : "";
        for (int suffix = 0; ; suffix++) {
            Path candidate = suffix == 0
                    ? destination
                    : destination.resolveSibling(baseName + " (" + suffix + ")" + extension);
            try {
                BufferedWriter writer = Files.newBufferedWriter(candidate, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return new NewAuditFile(candidate, writer);
            } catch (FileAlreadyExistsException e) {
                // Try the next numbered filename without overwriting an existing report.
            }
        }
    }

    private record NewAuditFile(Path path, BufferedWriter writer) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            writer.close();
        }
    }

    private static void field(BufferedWriter writer, String key, String value, boolean quote,
                              boolean comma) throws IOException {
        writer.write("  " + json(key) + ": " + (quote ? json(value) : value)
                + (comma ? "," : "") + "\n");
    }

    private static void writeStringArray(BufferedWriter writer, List<String> values)
            throws IOException {
        writer.write("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                writer.write(", ");
            }
            writer.write(json(values.get(i)));
        }
        writer.write("]");
    }

    private static void writeStringMap(BufferedWriter writer, Map<String, String> values)
            throws IOException {
        boolean first = true;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (isSensitiveKey(entry.getKey())) {
                continue;
            }
            if (!first) {
                writer.write(",\n");
            }
            writer.write("    " + json(entry.getKey()) + ": " + json(entry.getValue()));
            first = false;
        }
        writer.write("\n");
    }

    private static void csvRow(BufferedWriter writer, String section, String field, String value,
                               String rawAmount, String roundedAmount) throws IOException {
        writer.write(csv(section) + ";" + csv(field) + ";" + csv(value) + ";"
                + csv(rawAmount) + ";" + csv(roundedAmount) + "\n");
    }

    private static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String json(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    private static String instant(java.time.Instant instant, ZoneId zone) {
        return instant == null ? "" : HOUR_FORMAT.format(instant.atZone(zone));
    }

    private static boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        return normalized.contains("token") || normalized.contains("secret")
                || normalized.contains("api-key") || normalized.contains("apikey");
    }
}
