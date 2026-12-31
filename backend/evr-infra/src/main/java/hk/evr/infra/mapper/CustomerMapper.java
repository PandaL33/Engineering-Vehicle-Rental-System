package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.CustomerRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/** 客户档案（F-101/F-102）。 */
@Mapper
@DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
public interface CustomerMapper {

    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
    @Select("SELECT * FROM customer WHERE id = #{id} AND deleted_at IS NULL")
    CustomerRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定越权(403)与不存在(404)")
    @Select("SELECT * FROM customer WHERE id = #{id}")
    CustomerRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ, alias = "c")
    @Select("<script>SELECT * FROM customer c WHERE c.deleted_at IS NULL"
            + "<if test=\"q != null and q != ''\"> AND (c.name ILIKE '%' || #{q} || '%'"
            + " OR c.customer_no ILIKE '%' || #{q} || '%' OR c.phone LIKE '%' || #{q} || '%')</if>"
            + "<if test=\"sapCode != null and sapCode != ''\"> AND c.sap_code = #{sapCode}</if>"
            + " ORDER BY c.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<CustomerRow> search(@Param("q") String q, @Param("sapCode") String sapCode,
                             @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ, alias = "c")
    @Select("<script>SELECT count(*) FROM customer c WHERE c.deleted_at IS NULL"
            + "<if test=\"q != null and q != ''\"> AND (c.name ILIKE '%' || #{q} || '%'"
            + " OR c.customer_no ILIKE '%' || #{q} || '%' OR c.phone LIKE '%' || #{q} || '%')</if>"
            + "<if test=\"sapCode != null and sapCode != ''\"> AND c.sap_code = #{sapCode}</if></script>")
    long count(@Param("q") String q, @Param("sapCode") String sapCode);

    /** 查重（F-102）：同名或同电话均命中，忽略已软删。 */
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
    @Select("SELECT * FROM customer WHERE deleted_at IS NULL AND (name = #{name} OR phone = #{phone})")
    List<CustomerRow> findDuplicates(@Param("name") String name, @Param("phone") String phone);

    @Insert("INSERT INTO customer (id, customer_no, name, name_en, sap_code, contact_person, phone,"
            + " billing_address, payment_term_days, currency, credit_status, status, dept_id,"
            + " created_by, updated_by) VALUES (#{id}, #{customerNo}, #{name}, #{nameEn}, #{sapCode},"
            + " #{contactPerson}, #{phone}, #{billingAddress}, #{paymentTermDays}, #{currency},"
            + " #{creditStatus}, #{status}, #{deptId}, #{createdBy}, #{updatedBy})")
    int insert(CustomerRow row);

    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_UPDATE)
    @Update("UPDATE customer SET name = #{c.name}, name_en = #{c.nameEn}, sap_code = #{c.sapCode},"
            + " contact_person = #{c.contactPerson}, phone = #{c.phone}, billing_address = #{c.billingAddress},"
            + " payment_term_days = #{c.paymentTermDays}, credit_status = #{c.creditStatus},"
            + " status = #{c.status}, updated_at = now(), updated_by = #{c.updatedBy}, version = version + 1"
            + " WHERE id = #{c.id} AND version = #{c.version}")
    int update(@Param("c") CustomerRow row);
}
