package me.coderman.batteryams.telemetry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class TelemetryServiceApplication { public static void main(String[] args){SpringApplication.run(TelemetryServiceApplication.class,args);} }
