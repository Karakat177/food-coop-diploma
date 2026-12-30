package kz.foodcoop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FoodCoopApplication {
    public static void main(String[] args) {
        SpringApplication.run(FoodCoopApplication.class, args);
    }
}
