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
package template.service.templateorder.domains;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.io.Serializable;

@Data
@TableName("ADVICE_ORDER")
public class AdviceOrder implements Serializable {
    @TableId
    private String orderNo;   // 申请单号
    @Schema(description = "患者ID")
    private String patId;     // 患者ID
    @Schema(description = "项目代码")
    @NotEmpty(message = "项目代码不能为空")
    private String ordCode;   // 项目代码


    @NotNull(message = "申请数量不能为空")
    @Schema(description = "申请数量")
    private Integer num;   // 申请数量
}
