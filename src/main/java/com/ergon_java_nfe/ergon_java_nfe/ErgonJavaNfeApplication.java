package com.ergon_java_nfe.ergon_java_nfe;

import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;


@EnableRabbit
@EnableScheduling
@SpringBootApplication
public class ErgonJavaNfeApplication {

	static {
		// O Java_NFe registra XML integral dentro do método de envio (inclui dados pessoais e fiscais).
		// A aplicação mantém seus próprios logs de etapa e status sem gravar o payload transmitido.
		java.util.logging.Logger.getLogger("br.com.swconsultoria.nfe.Enviar")
				.setLevel(java.util.logging.Level.OFF);
	}

	public static void main(String[] args) {
		SpringApplication.run(ErgonJavaNfeApplication.class, args);
	}

}
