package hk.evr.infra.repository;

import hk.evr.infra.mapper.NumberSequenceMapper;
import org.springframework.stereotype.Repository;

/** 业务编号序列仓储（原子取号）。 */
@Repository
public class SequenceRepository {

    private final NumberSequenceMapper mapper;

    public SequenceRepository(NumberSequenceMapper mapper) {
        this.mapper = mapper;
    }

    public int next(String scope, String period, String prefix) {
        return mapper.next(scope, period, prefix);
    }
}
