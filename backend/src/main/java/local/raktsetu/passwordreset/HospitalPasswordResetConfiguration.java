package local.raktsetu.passwordreset;

import com.raktsetu.config.PasswordConfig;
import com.raktsetu.service.HospitalPasswordResetService;
import com.raktsetu.service.AccountSessionService;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EntityScan("com.raktsetu.entity")
@EnableJpaRepositories("com.raktsetu.repository")
@Import({PasswordConfig.class, AccountSessionService.class, HospitalPasswordResetService.class, HospitalPasswordResetRunner.class})
public class HospitalPasswordResetConfiguration {
}
