package vn.fitora.bootstrap.config;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.run.RunStore;

@Configuration(proxyBeanMethods = false)
class RunRecovery {
    private static final System.Logger LOG = System.getLogger(RunRecovery.class.getName());
    @Bean SmartInitializingSingleton recoverInterruptedRuns(RunStore runs) {
        return () -> LOG.log(System.Logger.Level.INFO, "Recovered {0} interrupted runs", runs.interruptRunning());
    }
}
