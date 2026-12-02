package pe.saludintegral.clinica.notificaciones;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pe.saludintegral.clinica.citas.Cita;
import pe.saludintegral.clinica.citas.CitaRepository;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class NotificacionService {
    private static final Sort ORDEN_RECIENTE = Sort.by(Sort.Direction.DESC, "creadaEn");

    private final NotificacionRepository notificacionRepository;
    private final CitaRepository citaRepository;
    private final ObjectProvider<EmailNotificationSender> emailSender;

    public void confirmar(Cita cita) {
        crearSiNueva(cita, Notificacion.Tipo.CONFIRMACION,
                "Su cita quedó confirmada para " + cita.getTurno().getInicio(), true);
    }

    public void reprogramar(Cita cita) {
        crearSiNueva(cita, Notificacion.Tipo.REPROGRAMACION,
                "Su cita fue reprogramada para " + cita.getTurno().getInicio(), false);
    }

    public void cancelar(Cita cita) {
        crearSiNueva(cita, Notificacion.Tipo.CANCELACION,
                "Su cita del " + cita.getTurno().getInicio() + " fue cancelada", true);
    }

    @Transactional(readOnly = true)
    public List<NotificacionResponse> listar() {
        return listar(null, null, null);
    }

    @Transactional(readOnly = true)
    public List<NotificacionResponse> listar(Notificacion.Tipo tipo,
                                             Notificacion.EstadoEntrega estadoEntrega,
                                             Long citaId) {
        if (tipo == null && estadoEntrega == null && citaId == null) {
            return notificacionRepository.findAllByOrderByCreadaEnDesc().stream()
                    .map(NotificacionResponse::desde).toList();
        }

        Specification<Notificacion> spec = Specification.where(null);
        if (tipo != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("tipo"), tipo));
        }
        if (estadoEntrega != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("estadoEntrega"), estadoEntrega));
        }
        if (citaId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("cita").get("id"), citaId));
        }

        return notificacionRepository.findAll(spec, ORDEN_RECIENTE).stream()
                .map(NotificacionResponse::desde).toList();
    }

    @Scheduled(fixedDelayString = "${app.notifications.reminder-scan-ms:60000}")
    public void generarRecordatorios() {
        LocalDateTime ahora = LocalDateTime.now();
        // Incluye citas reservadas dentro de las próximas 24 horas para no perder citas creadas
        // con menos de 23h de anticipación ni reprogramadas; la deduplicación por mensaje evita duplicados.
        List<Cita> citas = citaRepository.findByEstadoAndTurno_InicioBetween(
                Cita.Estado.RESERVADA, ahora, ahora.plusHours(24));
        citas.forEach(cita -> crearSiNueva(cita, Notificacion.Tipo.RECORDATORIO,
                "Recordatorio: tiene una cita programada para " + cita.getTurno().getInicio(), false));
    }

    @Scheduled(fixedDelayString = "${app.notifications.no-show-scan-ms:60000}")
    public void marcarCitasAusentes() {
        List<Cita> expiradas = citaRepository.findByEstadoAndTurno_FinBefore(
                Cita.Estado.RESERVADA, LocalDateTime.now());
        expiradas.forEach(cita -> cita.setEstado(Cita.Estado.AUSENTE));
        citaRepository.saveAll(expiradas);
    }

    private void crearSiNueva(Cita cita, Notificacion.Tipo tipo, String mensaje, boolean unicaPorCitaYTipo) {
        boolean yaExiste = unicaPorCitaYTipo
                ? notificacionRepository.existsByCitaIdAndTipo(cita.getId(), tipo)
                : notificacionRepository.existsByCitaIdAndTipoAndMensaje(cita.getId(), tipo, mensaje);
        if (yaExiste) {
            return;
        }

        String email = cita.getPaciente().getEmail();
        boolean tieneCorreo = email != null && !email.isBlank();
        String destinatario = tieneCorreo ? email.trim() : "Paciente " + cita.getPaciente().getDni();

        Notificacion notificacion = new Notificacion(
                null,
                cita,
                tipo,
                destinatario,
                mensaje,
                tieneCorreo ? Notificacion.EstadoEntrega.REGISTRADA : Notificacion.EstadoEntrega.SIN_CORREO,
                LocalDateTime.now());
        Notificacion registrada = notificacionRepository.save(notificacion);

        if (tieneCorreo) {
            emailSender.ifAvailable(sender -> {
                try {
                    sender.enviar(registrada);
                    registrada.setEstadoEntrega(Notificacion.EstadoEntrega.ENVIADA);
                } catch (RuntimeException exception) {
                    log.warn("No se pudo enviar el correo de notificación {} ({}): {}",
                            registrada.getId(), tipo, exception.getMessage());
                    registrada.setEstadoEntrega(Notificacion.EstadoEntrega.ERROR);
                }
                notificacionRepository.save(registrada);
            });
        }
    }
}
