package me.coderman.batteryams.preservation;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class PreservationServiceApplication { public static void main(String[] args){SpringApplication.run(PreservationServiceApplication.class,args);} }
