package com.finflow.notification;

import com.finflow.notification.notification.template.TemplateRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class NotificationServiceApplicationTests {

    @Autowired
    private TemplateRegistry templateRegistry;

    @Test
    void contextLoads() {
        assertThat(templateRegistry.all()).isNotEmpty();
    }
}
