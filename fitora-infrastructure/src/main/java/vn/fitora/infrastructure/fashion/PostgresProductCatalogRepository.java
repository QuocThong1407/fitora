package vn.fitora.infrastructure.fashion;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import vn.fitora.fashion.catalog.CatalogException;
import vn.fitora.fashion.catalog.CatalogSearch.Query;
import vn.fitora.fashion.catalog.Product;
import vn.fitora.fashion.catalog.ProductCatalogRepository;

@Component
public final class PostgresProductCatalogRepository implements ProductCatalogRepository {
    private final JdbcTemplate jdbc;

    public PostgresProductCatalogRepository(DataSource dataSource) {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(5);
    }

    @Override
    public List<Product> find(Query query, long offset, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT code, name, product_type, price AS price_vnd, in_stock
                FROM fashion.products
                WHERE in_stock IS NOT NULL
                """);
        List<Object> parameters = new ArrayList<>();
        if (query.type() != null) {
            sql.append("AND product_type = ?\n");
            parameters.add(query.type());
        }
        if (query.maxPrice() != null) {
            sql.append("AND price <= ?\n");
            parameters.add(query.maxPrice());
        }
        sql.append("ORDER BY in_stock DESC, price ASC, code ASC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);

        try {
            return jdbc.query(sql.toString(), (row, rowNumber) -> new Product(
                    row.getString("code"), row.getString("name"), row.getString("product_type"),
                    row.getInt("price_vnd"), row.getBoolean("in_stock")), parameters.toArray());
        } catch (DataAccessResourceFailureException | TransientDataAccessResourceException
                 | RecoverableDataAccessException | QueryTimeoutException e) {
            throw CatalogException.unavailable(e);
        } catch (UncategorizedSQLException e) {
            SQLException cause = e.getSQLException();
            if ("57014".equals(cause.getSQLState())) {
                throw CatalogException.unavailable(e);
            }
            throw e;
        }
    }
}
