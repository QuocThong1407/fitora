package vn.fitora;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import vn.fitora.infrastructure.conversation.InstanceIdentityGuard;
import vn.fitora.core.run.ConversationService;

@SpringBootApplication
public class FitoraBackendApplication {
    public static void main(String[] args) {
        var context = SpringApplication.run(FitoraBackendApplication.class, args);
        context.getBean(InstanceIdentityGuard.class).startMonitoring(() -> {
            context.getBean(ConversationService.class).stopAccepting();
            AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
            Thread.ofPlatform().daemon(true).start(() -> {
                try { Thread.sleep(5000); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                Runtime.getRuntime().halt(1);
            });
            System.exit(1);
        });
    }
}
