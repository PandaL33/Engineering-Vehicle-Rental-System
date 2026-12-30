package hk.evr.app.api.dto;

import lombok.Data;

/** 字典项出参。 */
@Data
public class DictItemDto {

    private String id;
    private String type;
    private String code;
    private String labelZhHant;
    private Integer sort;
    private Boolean isActive;
}
