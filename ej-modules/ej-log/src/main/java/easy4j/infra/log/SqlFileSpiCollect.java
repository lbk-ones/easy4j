package easy4j.infra.log;

import easy4j.infra.base.properties.EjLogProperties;
import easy4j.infra.common.utils.ListTs;
import easy4j.infra.dbaccess.SqlFileEnums;
import easy4j.infra.dbaccess.SqlFileSpi;

import java.util.List;

public class SqlFileSpiCollect implements SqlFileSpi {

    @Override
    public List<SqlFileEnums> collect() {
        if (EjLogProperties.isOperateLogEnabled()) {
            return ListTs.asList(SqlFileEnums.DB_OPERATE_LOG);
        }
        return List.of();
    }
}
