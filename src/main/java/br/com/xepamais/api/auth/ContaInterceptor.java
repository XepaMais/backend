package br.com.xepamais.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Toda rota com {idConta} só responde ao dono da conta (token válido da mesma conta).
//
// O id é lido das variáveis que o próprio Spring extraiu ao escolher o controller, e não do texto
// cru do endereço: assim "/api/conta/%35/perfil" (dígito codificado) ou "/api/conta;x=1/5/perfil"
// (parâmetro de caminho) não escapam da verificação. Qualquer rota nova com {idConta} já nasce
// protegida, mesmo fora dos prefixos atuais.
@Configuration
public class ContaInterceptor implements HandlerInterceptor, WebMvcConfigurer {
    public static final String ATRIBUTO_CONTA = "idContaLogada";
    public static final String ATRIBUTO_SESSAO = "idSessaoLogada";
    private static final String VARIAVEL_CONTA = "idConta";

    // Rotas sem {idConta} que mesmo assim exigem login (o dono vem do token).
    private static final Set<String> EXIGEM_LOGIN = Set.of("POST /api/imagens");

    private final SessaoService sessoes;

    public ContaInterceptor(SessaoService sessoes) {
        this.sessoes = sessoes;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this)
                .addPathPatterns("/api/**")
                // O painel admin tem token próprio (AdminInterceptor)
                .excludePathPatterns("/api/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;

        String idNaRota = variavelDaRota(request);
        String padrao = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        boolean exigeLogin = idNaRota != null
                || EXIGEM_LOGIN.contains(request.getMethod().toUpperCase() + " " + padrao);
        // Rotas públicas (vitrine, feiras, planos, login...) continuam abertas
        if (!exigeLogin) return true;

        String cabecalho = request.getHeader("Authorization");
        String token = null;
        if (cabecalho != null && cabecalho.startsWith("Bearer ")) {
            token = cabecalho.substring(7);
        }
        // Token assinado pela API e sessão ainda ativa
        Optional<ContaTokenService.DadosToken> logada = sessoes.validar(token);
        if (logada.isEmpty()) {
            return negar(response, HttpServletResponse.SC_UNAUTHORIZED, "Sessão expirada. Entre novamente.");
        }
        if (idNaRota != null && !mesmaConta(idNaRota, logada.get().idConta())) {
            return negar(response, HttpServletResponse.SC_FORBIDDEN, "Você não tem acesso a esta conta.");
        }
        request.setAttribute(ATRIBUTO_CONTA, logada.get().idConta());
        request.setAttribute(ATRIBUTO_SESSAO, logada.get().idSessao());
        return true;
    }

    @SuppressWarnings("unchecked")
    private static String variavelDaRota(HttpServletRequest request) {
        Object variaveis = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (variaveis instanceof Map<?, ?> mapa) {
            return ((Map<String, String>) mapa).get(VARIAVEL_CONTA);
        }
        return null;
    }

    // Compara como número ("007" e "7" são a mesma conta para o controller)
    private static boolean mesmaConta(String idNaRota, Integer idLogado) {
        try {
            return Integer.valueOf(idNaRota.trim()).equals(idLogado);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private boolean negar(HttpServletResponse response, int status, String mensagem) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"message\":\"" + mensagem + "\"}");
        return false;
    }
}
