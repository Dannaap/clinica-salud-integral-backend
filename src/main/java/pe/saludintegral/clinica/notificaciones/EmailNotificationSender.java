package pe.saludintegral.clinica.notificaciones;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.notifications.email", name = "enabled", havingValue = "true")
public class EmailNotificationSender {
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String from;

    public EmailNotificationSender(ObjectProvider<JavaMailSender> mailSenderProvider,
                                   @Value("${app.notifications.email.from:no-reply@clinica.test}") String from) {
        this.mailSenderProvider = mailSenderProvider;
        this.from = from;
    }

    public void enviar(Notificacion notificacion) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new MailSendException("SMTP no configurado (define SPRING_MAIL_HOST y credenciales).");
        }

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(notificacion.getDestinatario());
        message.setSubject("Clínica Salud Integral: " + notificacion.getTipo().name());
        message.setText(notificacion.getMensaje());
        mailSender.send(message);
    }
}
