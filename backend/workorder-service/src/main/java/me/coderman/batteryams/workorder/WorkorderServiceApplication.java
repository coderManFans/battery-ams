package me.coderman.batteryams.workorder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class WorkorderServiceApplication { public static void main(String[] args){ SpringApplication.run(WorkorderServiceApplication.class,args); } }
