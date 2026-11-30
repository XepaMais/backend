package br.com.xepamais.api.auth;

import br.com.xepamais.api.database.model.Conta;
import br.com.xepamais.api.database.repository.ContaRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;

// As contas da demonstração são usadas por todo mundo ao mesmo tempo.
// A rota é reconhecida pelo padrão escolhido pelo Spring (ex.: "/api/conta/{idConta}/senha"),
// e não pelo texto cru do endereço, para não ser contornada com o id codificado.
@Configuration
public class DemoInterceptor implements HandlerInterceptor, WebMvcConfigurer {
    private static final Set<String> BLOQUEADAS = Set.of(
            "PUT /api/conta/{idConta}/senha",
            "DELETE /api/conta/{idConta}",
            "DELETE /api/conta/{idConta}/dispositivos",
            "DELETE /api/conta/{idConta}/dispositivos/{idDispositivo}",
            "PUT /api/feirante/{idConta}/plano");

    private final ContaRepository contaRepository;

    public DemoInterceptor(ContaRepository contaRepository) {
        this.contaRepository = contaRepository;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/conta/**", "/api/feirante/**").order(10);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String padrao = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (padrao == null || !BLOQUEADAS.contains(request.getMethod().toUpperCase() + " " + padrao)) return true;

        // O ContaInterceptor (que roda antes) já conferiu que o token é desta conta
        Object idConta = request.getAttribute(ContaInterceptor.ATRIBUTO_CONTA);
        if (!(idConta instanceof Integer id)) return true;
        Conta conta = contaRepository.findById(id).orElse(null);
        if (conta == null || !ContaDemo.ehDemo(conta.getEmail())) return true;

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"message\":\"Na demonstração essa ação fica bloqueada. "
                + "Crie sua conta grátis para usar todos os recursos.\"}");
        return false;
    }
}
