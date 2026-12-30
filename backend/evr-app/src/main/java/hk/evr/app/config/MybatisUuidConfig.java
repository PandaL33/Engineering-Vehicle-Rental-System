package hk.evr.app.config;

import com.baomidou.mybatisplus.autoconfigure.ConfigurationCustomizer;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import hk.evr.infra.db.type.UuidTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 注册 {@link UUID} 类型处理器。
 *
 * <p>MyBatis 默认注册表不含 UUID：不注册时 {@code SELECT *} 的 uuid 列会静默映射为 null
 * （登录后取不到 userId），显式注册后读写都按 uuid 处理。
 */
@Component
public class MybatisUuidConfig implements ConfigurationCustomizer {

    @Override
    public void customize(MybatisConfiguration configuration) {
        UuidTypeHandler handler = new UuidTypeHandler();
        configuration.getTypeHandlerRegistry().register(UUID.class, handler);
        configuration.getTypeHandlerRegistry().register(UUID.class, JdbcType.OTHER, handler);
    }
}
