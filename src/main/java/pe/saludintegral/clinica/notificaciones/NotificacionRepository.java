package pe.saludintegral.clinica.notificaciones;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface NotificacionRepository
        extends JpaRepository<Notificacion, Long>, JpaSpecificationExecutor<Notificacion> {
    boolean existsByCitaIdAndTipo(Long citaId, Notificacion.Tipo tipo);
    boolean existsByCitaIdAndTipoAndMensaje(Long citaId, Notificacion.Tipo tipo, String mensaje);
    List<Notificacion> findAllByOrderByCreadaEnDesc();
    List<Notificacion> findByCitaPacienteIdOrderByCreadaEnDesc(Long pacienteId);
    List<Notificacion> findByCitaTurnoInicioBetweenAndTipo(LocalDateTime desde, LocalDateTime hasta,
                                                            Notificacion.Tipo tipo);
}