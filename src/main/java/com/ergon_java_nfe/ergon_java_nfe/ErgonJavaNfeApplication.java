package com.ergon_java_nfe.ergon_java_nfe;

import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;


@EnableRabbit
@SpringBootApplication
public class ErgonJavaNfeApplication {

	public static void main(String[] args) {
		SpringApplication.run(ErgonJavaNfeApplication.class, args);
	}

}
