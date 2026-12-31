package hk.evr.infra.repository;

import hk.evr.infra.db.entity.DictItemRow;
import hk.evr.infra.mapper.DictItemMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 字典仓储（全局主数据，不做行级隔离，但仍经 Mapper 层的 scope 片段登记）。 */
@Repository
public class DictItemRepository {

    private final DictItemMapper mapper;

    public DictItemRepository(DictItemMapper mapper) {
        this.mapper = mapper;
    }

    public List<DictItemRow> byType(String type, boolean activeOnly) {
        return mapper.selectByType(type, activeOnly);
    }

    /** 内部计算（默认缓冲等）读取，不要求 org:read。 */
    public List<DictItemRow> byTypeInternal(String type) {
        return mapper.selectByTypeInternal(type);
    }

    public boolean existsActiveCode(String type, String code) {
        return mapper.selectByType(type, true).stream().anyMatch(item -> item.getCode().equals(code));
    }
}
