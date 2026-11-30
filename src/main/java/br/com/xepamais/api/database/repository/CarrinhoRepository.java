package br.com.xepamais.api.database.repository;

import br.com.xepamais.api.database.model.Carrinho;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CarrinhoRepository extends JpaRepository<Carrinho, Integer> {
    Optional<Carrinho> findByConsumidor_Id(Integer idConsumidor);

    // Checkout: um de cada vez por consumidor (evita compra duplicada em cliques/reenvios simultâneos)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Carrinho c where c.consumidor.conta.id = :idConta")
    Optional<Carrinho> travarDaConta(@Param("idConta") Integer idConta);
}
