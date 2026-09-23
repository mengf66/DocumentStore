package com.feng.documentstore;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.feng.documentstore.mapper")
public class DocumentStoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocumentStoreApplication.class, args);
    }

}
