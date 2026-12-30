package com.viet.aodai.product.repository;

import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.product.repository.custom.ProductRepositoryCustom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long>, ProductRepositoryCustom {
    @Query("select distinct p.brand from Product p where p.deleted = false order by p.brand")
    List<String> findBrands();

    Optional<Product> findByIdAndDeletedFalse(Long id);
}
