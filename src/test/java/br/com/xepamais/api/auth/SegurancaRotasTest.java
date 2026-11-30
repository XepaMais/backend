package br.com.xepamais.api.auth;

import br.com.xepamais.api.database.model.Conta;
import br.com.xepamais.api.database.model.Consumidor;
import br.com.xepamais.api.database.repository.ConsumidorRepository;
import br.com.xepamais.api.database.repository.ContaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.util.UUID;

import static br.com.xepamais.api.TokenDaRota.comoConta;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Rotas da conta: só o dono (com token válido) entra, mesmo com o endereço escrito de outro jeito.
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:seguranca;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class SegurancaRotasTest {

    @Autowired WebApplicationContext contexto;
    @Autowired SessaoService sessoes;
    @Autowired ContaRepository contaRepository;
    @Autowired ConsumidorRepository consumidorRepository;

    MockMvc mvc;
    Integer vitima;
    Integer atacante;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).build();
        vitima = consumidor("Vitima");
        atacante = consumidor("Atacante");
    }

    private Integer consumidor(String nome) {
        Conta conta = new Conta();
        conta.setNome(nome);
        conta.setEmail(UUID.randomUUID() + "@teste.com");
        conta.setSenha("x");
        conta.setTelefone("11999999999");
        conta = contaRepository.save(conta);
        Consumidor consumidor = new Consumidor();
        consumidor.setConta(conta);
        consumidorRepository.save(consumidor);
        return conta.getId();
    }

    // "%3N" é o dígito N codificado: o Spring decodifica e chega no mesmo {idConta}
    private static String codificado(Integer id) {
        StringBuilder sb = new StringBuilder();
        for (char c : String.valueOf(id).toCharArray()) {
            sb.append("%3").append(c);
        }
        return sb.toString();
    }

    @Test
    void semTokenNaoEntra() throws Exception {
        mvc.perform(get("/api/consumidor/" + vitima + "/carrinho")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/conta/" + vitima + "/perfil")).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenDeOutraContaNaoEntra() throws Exception {
        mvc.perform(get("/api/conta/" + vitima + "/perfil").with(comoConta(sessoes, atacante)))
                .andExpect(status().isForbidden());
    }

    @Test
    void idCodificadoNaoPulaOLogin() throws Exception {
        mvc.perform(get(URI.create("/api/conta/" + codificado(vitima) + "/perfil")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URI.create("/api/conta/" + codificado(vitima) + "/perfil")).with(comoConta(sessoes, atacante)))
                .andExpect(status().isForbidden());
    }

    @Test
    void parametroDeCaminhoNaoPulaOLogin() throws Exception {
        mvc.perform(get(URI.create("/api/conta;x=1/" + vitima + "/perfil")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URI.create("/api/conta/" + vitima + ";x=1/perfil")).with(comoConta(sessoes, atacante)))
                .andExpect(status().isForbidden());
    }

    @Test
    void contaDaDemoNaoTrocaSenhaNemComIdCodificado() throws Exception {
        Conta conta = new Conta();
        conta.setNome("Demo");
        conta.setEmail(UUID.randomUUID() + ContaDemo.DOMINIO);
        conta.setSenha("x");
        conta = contaRepository.save(conta);
        String corpo = "{\"senhaAtual\":\"x\",\"novaSenha\":\"outrasenha123\"}";
        mvc.perform(put("/api/conta/" + conta.getId() + "/senha").with(comoConta(sessoes, conta.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isForbidden());
        mvc.perform(put(URI.create("/api/conta/" + codificado(conta.getId()) + "/senha"))
                        .with(comoConta(sessoes, conta.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isForbidden());
    }

    @Test
    void envioDeFotoExigeLogin() throws Exception {
        mvc.perform(post("/api/imagens").contentType(MediaType.APPLICATION_JSON).content("{\"dataUrl\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rotasPublicasContinuamAbertas() throws Exception {
        mvc.perform(get("/api/xepas")).andExpect(status().isOk());
        mvc.perform(get("/api/financeiro/categorias")).andExpect(status().isOk());
    }

    @Test
    void donoContinuaEntrando() throws Exception {
        mvc.perform(get("/api/conta/" + vitima + "/perfil").with(comoConta(sessoes, vitima)))
                .andExpect(status().isOk());
    }
}
