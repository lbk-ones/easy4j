/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ${currentPackageName};
<#list importList as imp>
import ${imp};
</#list>
import io.github.lbkones.mapstruct.TransferMapper;
import org.mapstruct.Mapper;
import org.mapstruct.factory.Mappers;
<#list lineList as line>
${line}
</#list>
<#list annotationList as anno>
@${anno}
</#list>
@Mapper(uses = {TransferMapper.class})
public interface ${mapperStructInterfaceName} {
    ${mapperStructInterfaceName} instance = Mappers.getMapper(${mapperStructInterfaceName}.class);

<#list methodList as method>
    ${method.returnTypeName} ${method.methodName}(${method.params});
</#list>


}