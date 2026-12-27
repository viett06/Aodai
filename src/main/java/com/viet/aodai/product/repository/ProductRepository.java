package com.viet.aodai.product.repository;

import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.product.repository.custom.ProductRepositoryCustom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long>, ProductRepositoryCustom {
    @Query("select distinct p.brand from Product p order by p.brand")
    List<String> findBrands();
}
