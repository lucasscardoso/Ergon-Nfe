package com.ergon_java_nfe.ergon_java_nfe.controller;

import com.ergon_java_nfe.ergon_java_nfe.service.ValidadeCertificadoResponse;
import com.ergon_java_nfe.ergon_java_nfe.service.ValidadeCertificadoService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/nfe/certificado")
public class ValidadeCertificadoController {
    private final ValidadeCertificadoService service;

    public ValidadeCertificadoController(ValidadeCertificadoService service) {
        this.service = service;
    }

    @GetMapping("/validade")
    public ValidadeCertificadoResponse consultarValidade() {
        return service.consultar();
    }
}
