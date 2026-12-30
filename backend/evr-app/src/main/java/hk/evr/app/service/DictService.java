package hk.evr.app.service;

import hk.evr.app.api.dto.DictItemDto;
import hk.evr.infra.db.entity.DictItemRow;
import hk.evr.infra.repository.DictItemRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 字典查询（F-1804 的最小落地：岗位等枚举由字典表驱动）。 */
@Service
public class DictService {

    private final DictItemRepository dictItemRepository;

    public DictService(DictItemRepository dictItemRepository) {
        this.dictItemRepository = dictItemRepository;
    }

    public List<DictItemDto> byType(String type, boolean activeOnly) {
        List<DictItemDto> items = new ArrayList<>();
        for (DictItemRow row : dictItemRepository.byType(type, activeOnly)) {
            DictItemDto dto = new DictItemDto();
            dto.setId(row.getId().toString());
            dto.setType(row.getType());
            dto.setCode(row.getCode());
            dto.setLabelZhHant(row.getLabelZhHant());
            dto.setSort(row.getSort());
            dto.setIsActive(row.getIsActive());
            items.add(dto);
        }
        return items;
    }
}
