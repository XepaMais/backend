package br.com.xepamais.api.consumidor;

import br.com.xepamais.api.TokenDaRota;
import br.com.xepamais.api.auth.SessaoService;
import br.com.xepamais.api.database.model.Conta;
import br.com.xepamais.api.database.model.Consumidor;
import br.com.xepamais.api.database.model.Feira;
import br.com.xepamais.api.database.model.Feirante;
import br.com.xepamais.api.database.repository.ConsumidorRepository;
import br.com.xepamais.api.database.repository.ContaRepository;
import br.com.xepamais.api.database.repository.FeiraRepository;
import br.com.xepamais.api.database.repository.FeiranteRepository;
import br.com.xepamais.api.database.repository.PedidoRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Regras do checkout e da retirada que não podem depender do front.
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:checkout;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class CheckoutRegrasTest {

    @Autowired WebApplicationContext contexto;
    @Autowired SessaoService sessoes;
    @Autowired ContaRepository contaRepository;
    @Autowired FeiranteRepository feiranteRepository;
    @Autowired ConsumidorRepository consumidorRepository;
    @Autowired FeiraRepository feiraRepository;
    @Autowired PedidoRepository pedidoRepository;

    MockMvc mvc;
    Integer contaFeirante;
    Integer contaConsumidor;
    Integer idFeira;

    @BeforeEach
    void preparar() {
        mvc = TokenDaRota.mockMvc(contexto, sessoes);
        Feira feira = new Feira();
        feira.setNome("Feira " + UUID.randomUUID().toString().substring(0, 6));
        feira.setEndereco("Rua Clélia");
        feira.setNumero("100");
        feira.setCidade("São Paulo");
        feira.setUf("SP");
        feira.setHorarioInicio(LocalTime.of(7, 0));
        feira.setHorarioFim(LocalTime.of(13, 0));
        idFeira = feiraRepository.save(feira).getId();

        Feirante feirante = new Feirante();
        feirante.setConta(conta("Feirante"));
        feirante.setNomeFantasia("Barraca Teste");
        feirante.setFeiras(new HashSet<>(Set.of(feira)));
        feiranteRepository.save(feirante);
        contaFeirante = feirante.getConta().getId();

        Consumidor consumidor = new Consumidor();
        consumidor.setConta(conta("Consumidor"));
        consumidorRepository.save(consumidor);
        contaConsumidor = consumidor.getConta().getId();
    }

    private Conta conta(String nome) {
        Conta conta = new Conta();
        conta.setNome(nome + " Teste");
        conta.setEmail(UUID.randomUUID() + "@teste.com");
        conta.setSenha("x");
        conta.setTelefone("11999999999");
        return contaRepository.save(conta);
    }

    private Integer publicar(String preco, int quantidade) throws Exception {
        String corpo = """
                {"nome":"Xepa","categoria":"Frutas","preco":%s,"quantidade":%d,"idFeira":%d}"""
                .formatted(preco, quantidade, idFeira);
        String resposta = mvc.perform(post("/api/feirante/" + contaFeirante + "/xepas")
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(resposta, "$.id");
    }

    private String comprar(Integer idXepa, int quantidade, String totalEsperado) {
        String total = totalEsperado == null ? "" : ",\"totalEsperado\":" + totalEsperado;
        return """
                {"itens":[{"idXepa":%d,"quantidade":%d}],"recebimento":{"tipo":"retirada"}%s}"""
                .formatted(idXepa, quantidade, total);
    }

    private String pedidos() {
        return "/api/consumidor/" + contaConsumidor + "/pedidos";
    }

    @Test
    void compraEnviadaDuasVezesNaoDuplica() throws Exception {
        Integer xepa = publicar("10.00", 5);
        String primeira = mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON)
                        .content(comprar(xepa, 2, "20.00")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String segunda = mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON)
                        .content(comprar(xepa, 2, "20.00")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        Integer idPrimeira = JsonPath.read(primeira, "$[0].id");
        Integer idSegunda = JsonPath.read(segunda, "$[0].id");
        assertEquals(idPrimeira, idSegunda, "o reenvio deve devolver o mesmo pedido");
        mvc.perform(get(pedidos())).andExpect(jsonPath("$", hasSize(1)));
        // Estoque baixou uma vez só: 5 - 2 = 3
        mvc.perform(get("/api/xepas/" + xepa)).andExpect(jsonPath("$.quantidade").value(3));

        // Depois de cancelar, comprar de novo é uma compra nova
        mvc.perform(post(pedidos() + "/" + idPrimeira + "/cancelar")).andExpect(status().isOk());
        mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON).content(comprar(xepa, 2, null)))
                .andExpect(status().isCreated());
        mvc.perform(get(pedidos())).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void totalDiferenteDoCalculadoNaApiRecusaACompra() throws Exception {
        Integer xepa = publicar("10.00", 5);
        // A pessoa viu R$ 1,00 (front adulterado ou preço antigo): a API calcula R$ 20,00 e recusa
        mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON).content(comprar(xepa, 2, "1.00")))
                .andExpect(status().isConflict());
        mvc.perform(get(pedidos())).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/xepas/" + xepa)).andExpect(jsonPath("$.quantidade").value(5));
    }

    @Test
    void naoVendeMaisQueOEstoque() throws Exception {
        Integer xepa = publicar("10.00", 2);
        mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON).content(comprar(xepa, 3, null)))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/xepas/" + xepa)).andExpect(jsonPath("$.quantidade").value(2));
    }

    @Test
    void codigoDeRetiradaTemLimiteDeTentativas() throws Exception {
        Integer xepa = publicar("10.00", 5);
        String compra = mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON).content(comprar(xepa, 1, null)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Integer idPedido = JsonPath.read(compra, "$[0].id");
        String codigo = JsonPath.read(compra, "$[0].codigo");
        String errado = codigo.equals("1000") ? "1001" : "1000";
        String retirada = "/api/feirante/" + contaFeirante + "/pedidos/" + idPedido + "/retirada";

        for (int i = 0; i < 5; i++) {
            mvc.perform(post(retirada).contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + errado + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        // Bloqueado, mesmo com o código certo
        mvc.perform(post(retirada).contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\"}"))
                .andExpect(status().isTooManyRequests());
        assertEquals("PAGO", pedidoRepository.findById(idPedido).orElseThrow().getStatus());
    }

    @Test
    void consumidorNaoCancelaPedidoRetirado() throws Exception {
        Integer xepa = publicar("10.00", 5);
        String compra = mvc.perform(post(pedidos()).contentType(MediaType.APPLICATION_JSON).content(comprar(xepa, 1, null)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Integer idPedido = JsonPath.read(compra, "$[0].id");
        String codigo = JsonPath.read(compra, "$[0].codigo");
        mvc.perform(post("/api/feirante/" + contaFeirante + "/pedidos/" + idPedido + "/retirada")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(pedidos() + "/" + idPedido + "/cancelar")).andExpect(status().isConflict());
        // Saldo de saque só depois da retirada
        mvc.perform(get("/api/financeiro/" + contaFeirante + "/saldo"))
                .andExpect(jsonPath("$.disponivel").value(8.50)); // 10,00 - 15% do plano Semente
    }
}
