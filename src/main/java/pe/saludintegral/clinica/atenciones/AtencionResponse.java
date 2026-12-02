package pe.saludintegral.clinica.atenciones;

import java.time.LocalDateTime;

public record AtencionResponse(Long id, Long citaId, Long pacienteId, String paciente, String dniPaciente,
                               Long medicoId, String medico, String especialidad, String motivoConsulta,
                               String diagnostico, String codigoCie10, String notas, LocalDateTime creadaEn) {
    static AtencionResponse desde(Atencion atencion) {
        var paciente = atencion.getCita().getPaciente();
        var especialidad = atencion.getCita().getTurno().getMedico().getEspecialidad().getNombre();
        return new AtencionResponse(atencion.getId(), atencion.getCita().getId(), paciente.getId(),
                paciente.getNombres() + " " + paciente.getApellidos(), paciente.getDni(),
                atencion.getMedico().getId(),
                atencion.getMedico().getNombres() + " " + atencion.getMedico().getApellidos(),
                especialidad,
                atencion.getMotivoConsulta(), atencion.getDiagnostico(), atencion.getCodigoCie10(),
                atencion.getNotas(), atencion.getCreadaEn());
    }
}
