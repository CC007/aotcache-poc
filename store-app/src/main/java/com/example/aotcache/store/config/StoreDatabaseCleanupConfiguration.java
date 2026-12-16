package com.example.aotcache.store.config;

import java.nio.file.Path;
import javax.sql.DataSource;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Guarantees {@code store.db.dir} cleanup executes using the fully resolved Spring
 * {@link Environment} (including {@code @DynamicPropertySource} test overrides and CLI args)
 * strictly before any {@link DataSource} bean is instantiated.
 */
@Configuration(proxyBeanMethods = false)
public class StoreDatabaseCleanupConfiguration {

    static final String CLEANER_BEAN_NAME = "storeDatabaseDirectoryInitializer";

    @Bean(name = CLEANER_BEAN_NAME)
    public StoreDatabaseDirectoryInitializer storeDatabaseDirectoryInitializer(Environment environment) {
        boolean cleanOnStartup = environment.getProperty("store.db.clean-on-startup", Boolean.class, true);
        String configuredDir = environment.getProperty("store.db.dir", StoreDatabaseProperties.DEFAULT_DIR);
        Path dbDir = Path.of(configuredDir).toAbsolutePath().normalize();
        StoreDatabaseCleanerListener.cleanDirectoryIfConfigured(dbDir, cleanOnStartup);
        return new StoreDatabaseDirectoryInitializer(dbDir, cleanOnStartup);
    }

    @Bean
    public static BeanFactoryPostProcessor dataSourceDependsOnDirectoryCleanerPostProcessor() {
        return new DataSourceDependsOnCleanerPostProcessor();
    }

    public record StoreDatabaseDirectoryInitializer(Path dbDir, boolean cleanedOnStartup) {
    }

    static final class DataSourceDependsOnCleanerPostProcessor implements BeanFactoryPostProcessor {

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
            String[] dataSourceBeanNames = beanFactory.getBeanNamesForType(DataSource.class, true, false);
            for (String beanName : dataSourceBeanNames) {
                BeanDefinition definition = beanFactory.getBeanDefinition(beanName);
                definition.setDependsOn(appendDependsOn(definition.getDependsOn(), CLEANER_BEAN_NAME));
            }
        }

        private static String[] appendDependsOn(String[] existing, String additionalBean) {
            if (existing == null || existing.length == 0) {
                return new String[] {additionalBean};
            }
            for (String dep : existing) {
                if (additionalBean.equals(dep)) {
                    return existing;
                }
            }
            String[] merged = new String[existing.length + 1];
            System.arraycopy(existing, 0, merged, 0, existing.length);
            merged[existing.length] = additionalBean;
            return merged;
        }
    }
}
