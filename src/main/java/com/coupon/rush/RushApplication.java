package com.coupon.rush;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RushApplication {

	public static void main(String[] args) {
		SpringApplication.run(RushApplication.class, args);
	}

}
