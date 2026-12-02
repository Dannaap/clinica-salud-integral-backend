package pe.saludintegral.clinica.reportes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import lombok.RequiredArgsConstructor;
import pe.saludintegral.clinica.atenciones.Atencion;
import pe.saludintegral.clinica.atenciones.AtencionRepository;
import pe.saludintegral.clinica.atenciones.RecetaRepository;
import pe.saludintegral.clinica.citas.Cita;
import pe.saludintegral.clinica.citas.CitaRepository;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReporteService {
    private static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String PDF_TYPE = "application/pdf";
    private static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final AtencionRepository atencionRepository;
    private final CitaRepository citaRepository;
    private final RecetaRepository recetaRepository;

    public ReporteDiario obtenerDiario(LocalDate fecha) {
        LocalDateTime inicio = fecha.atStartOfDay();
        LocalDateTime fin = fecha.plusDays(1).atStartOfDay();

        List<Cita> citasDelDia = citaRepository
                .findByTurnoInicioGreaterThanEqualAndTurnoInicioLessThanOrderByTurnoInicioAsc(inicio, fin);
        long atendidas = citasDelDia.stream().filter(c -> c.getEstado() == Cita.Estado.ATENDIDA).count();
        long ausentes = citasDelDia.stream().filter(c -> c.getEstado() == Cita.Estado.AUSENTE).count();
        long canceladas = citasDelDia.stream().filter(c -> c.getEstado() == Cita.Estado.CANCELADA).count();
        long total = citasDelDia.size();
        double porcentajeAusentismo = atendidas + ausentes == 0 ? 0 : (double) ausentes * 100 / (atendidas + ausentes);

        List<Atencion> atencionesDelDia = atencionRepository
                .findByCitaTurnoInicioGreaterThanEqualAndCitaTurnoInicioLessThanOrderByCitaTurnoInicioDesc(inicio, fin);

        Map<Long, Atencion> atencionPorCita = atencionesDelDia.stream()
                .collect(Collectors.toMap(a -> a.getCita().getId(), Function.identity(), (a, b) -> a));

        Map<Long, String> recetasPorAtencion = atencionesDelDia.stream()
                .collect(Collectors.toMap(Atencion::getId, a -> resumenRecetas(a.getId())));

        List<ReporteDiario.FilaAtencion> filasAtenciones = atencionesDelDia.stream()
                .map(atencion -> {
                    var paciente = atencion.getCita().getPaciente();
                    return new ReporteDiario.FilaAtencion(
                            paciente.getNombres() + " " + paciente.getApellidos(),
                            paciente.getDni(),
                            atencion.getMedico().getNombres() + " " + atencion.getMedico().getApellidos(),
                            atencion.getDiagnostico(),
                            atencion.getCodigoCie10(),
                            recetasPorAtencion.getOrDefault(atencion.getId(), ""));
                }).toList();

        List<ReporteDiario.FilaCita> filasCitas = citasDelDia.stream()
                .map(cita -> {
                    var paciente = cita.getPaciente();
                    var medico = cita.getTurno().getMedico();
                    var medicoUsuario = medico.getUsuario();
                    Atencion atencion = atencionPorCita.get(cita.getId());
                    String diagnostico = atencion != null ? atencion.getDiagnostico() : "";
                    String cie10 = atencion != null ? atencion.getCodigoCie10() : "";
                    String recetas = atencion != null ? recetasPorAtencion.getOrDefault(atencion.getId(), "") : "";
                    String motivo = cita.getMotivo() != null ? cita.getMotivo() : "";
                    return new ReporteDiario.FilaCita(
                            cita.getId(),
                            cita.getTurno().getInicio().toLocalTime().format(FORMATO_HORA),
                            paciente.getNombres() + " " + paciente.getApellidos(),
                            paciente.getDni(),
                            medicoUsuario.getNombres() + " " + medicoUsuario.getApellidos(),
                            medico.getEspecialidad().getNombre(),
                            cita.getEstado().name(),
                            motivo,
                            diagnostico,
                            cie10,
                            recetas);
                }).toList();

        return new ReporteDiario(fecha, total, atendidas, ausentes, canceladas, porcentajeAusentismo,
                filasAtenciones, filasCitas);
    }

    public ReporteArchivo excel(LocalDate fecha) throws IOException {
        ReporteDiario reporte = obtenerDiario(fecha);
        long reservadas = Math.max(0, reporte.totalCitas() - reporte.atendidas() - reporte.ausentes() - reporte.canceladas());

        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var resumen = workbook.createSheet("Resumen diario");
            String[] encabezados = {"Fecha", "Total citas", "Atendidas", "Ausentes", "Canceladas", "Reservadas", "% ausentismo"};
            Row encabezado = resumen.createRow(0);
            for (int indice = 0; indice < encabezados.length; indice++) {
                encabezado.createCell(indice).setCellValue(encabezados[indice]);
            }
            Row datos = resumen.createRow(1);
            datos.createCell(0).setCellValue(fecha.toString());
            datos.createCell(1).setCellValue(reporte.totalCitas());
            datos.createCell(2).setCellValue(reporte.atendidas());
            datos.createCell(3).setCellValue(reporte.ausentes());
            datos.createCell(4).setCellValue(reporte.canceladas());
            datos.createCell(5).setCellValue(reservadas);
            datos.createCell(6).setCellValue(reporte.porcentajeAusentismo());
            for (int indice = 0; indice < encabezados.length; indice++) {
                resumen.autoSizeColumn(indice);
            }

            var detalle = workbook.createSheet("Detalle operativo");
            String[] columnas = {"Hora", "Paciente", "DNI", "Médico", "Especialidad", "Estado", "Motivo", "Diagnóstico", "CIE-10", "Recetas"};
            Row filaEncabezado = detalle.createRow(0);
            for (int indice = 0; indice < columnas.length; indice++) {
                filaEncabezado.createCell(indice).setCellValue(columnas[indice]);
            }
            for (int fila = 0; fila < reporte.citas().size(); fila++) {
                var cita = reporte.citas().get(fila);
                Row registro = detalle.createRow(fila + 1);
                registro.createCell(0).setCellValue(cita.hora());
                registro.createCell(1).setCellValue(cita.paciente());
                registro.createCell(2).setCellValue(cita.dni());
                registro.createCell(3).setCellValue(cita.medico());
                registro.createCell(4).setCellValue(cita.especialidad());
                registro.createCell(5).setCellValue(etiquetaEstado(cita.estado()));
                registro.createCell(6).setCellValue(cita.motivo());
                registro.createCell(7).setCellValue(cita.diagnostico());
                registro.createCell(8).setCellValue(cita.codigoCie10());
                registro.createCell(9).setCellValue(cita.recetaResumen());
            }
            for (int indice = 0; indice < columnas.length; indice++) {
                detalle.autoSizeColumn(indice);
            }
            workbook.write(output);
            return new ReporteArchivo("reporte-clinica-" + fecha + ".xlsx", XLSX_TYPE, output.toByteArray());
        }
    }

    public ReporteArchivo pdf(LocalDate fecha) throws IOException {
        ReporteDiario reporte = obtenerDiario(fecha);
        long reservadas = Math.max(0, reporte.totalCitas() - reporte.atendidas() - reporte.ausentes() - reporte.canceladas());

        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4.rotate());
            PdfWriter.getInstance(document, output);
            document.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8.5f);

            Paragraph titulo = new Paragraph("Reporte operativo diario - " + fecha, titleFont);
            titulo.setAlignment(Element.ALIGN_CENTER);
            document.add(titulo);
            document.add(new Paragraph("Citas: " + reporte.totalCitas()
                    + " | Atendidas: " + reporte.atendidas()
                    + " | Ausentes: " + reporte.ausentes()
                    + " | Canceladas: " + reporte.canceladas()
                    + " | Reservadas: " + reservadas
                    + " | Ausentismo: " + String.format(java.util.Locale.ROOT, "%.2f%%", reporte.porcentajeAusentismo()),
                    FontFactory.getFont(FontFactory.HELVETICA, 10)));
            document.add(new Paragraph(" "));

            if (reporte.citas().isEmpty()) {
                document.add(new Paragraph("No se registraron citas operativas para esta fecha.", cellFont));
            } else {
                PdfPTable tabla = new PdfPTable(new float[]{0.8f, 1.9f, 1.0f, 1.9f, 1.1f, 2.3f, 0.8f, 1.8f});
                tabla.setWidthPercentage(100);
                for (String encabezado : List.of("Hora", "Paciente", "DNI", "Médico / Esp.", "Estado",
                        "Diagnóstico / Motivo", "CIE-10", "Recetas")) {
                    tabla.addCell(new Phrase(encabezado, headerFont));
                }
                for (var cita : reporte.citas()) {
                    String detalleClinico = !cita.diagnostico().isBlank()
                            ? cita.diagnostico()
                            : (cita.motivo().isBlank() ? "-" : cita.motivo());
                    tabla.addCell(new Phrase(cita.hora(), cellFont));
                    tabla.addCell(new Phrase(cita.paciente(), cellFont));
                    tabla.addCell(new Phrase(cita.dni(), cellFont));
                    tabla.addCell(new Phrase(cita.medico() + " (" + cita.especialidad() + ")", cellFont));
                    tabla.addCell(new Phrase(etiquetaEstado(cita.estado()), cellFont));
                    tabla.addCell(new Phrase(detalleClinico, cellFont));
                    tabla.addCell(new Phrase(cita.codigoCie10().isBlank() ? "-" : cita.codigoCie10(), cellFont));
                    tabla.addCell(new Phrase(cita.recetaResumen().isBlank() ? "-" : cita.recetaResumen(), cellFont));
                }
                document.add(tabla);
            }

            document.close();
            return new ReporteArchivo("reporte-clinica-" + fecha + ".pdf", PDF_TYPE, output.toByteArray());
        }
    }

    private String resumenRecetas(Long atencionId) {
        return recetaRepository.findByAtencionIdOrderById(atencionId).stream()
                .map(receta -> receta.getMedicamento() + " (" + receta.getDosis() + ")")
                .reduce((primera, siguiente) -> primera + "; " + siguiente)
                .orElse("");
    }

    private String etiquetaEstado(String estado) {
        return switch (estado) {
            case "ATENDIDA" -> "Atendida";
            case "AUSENTE" -> "No asistió";
            case "CANCELADA" -> "Cancelada";
            case "RESERVADA" -> "Reservada";
            default -> estado;
        };
    }
}
