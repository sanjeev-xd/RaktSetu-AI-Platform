package local.raktsetu.passwordreset;

import com.raktsetu.service.HospitalPasswordResetService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev & !prod")
@ConditionalOnProperty(name = "app.hospital-password-reset.enabled", havingValue = "true")
public class HospitalPasswordResetRunner implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(HospitalPasswordResetRunner.class);

    private final HospitalPasswordResetService resetService;
    private final String email;
    private final String newPassword;

    public HospitalPasswordResetRunner(HospitalPasswordResetService resetService,
                                       @Value("${HOSPITAL_PASSWORD_RESET_EMAIL:}") String email,
                                       @Value("${HOSPITAL_PASSWORD_RESET_NEW_PASSWORD:}") String newPassword) {
        this.resetService = resetService;
        this.email = email;
        this.newPassword = newPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        resetService.resetHospitalPassword(email, newPassword);
        LOGGER.info("Local development password reset completed for the requested HOSPITAL account.");
    }
}
