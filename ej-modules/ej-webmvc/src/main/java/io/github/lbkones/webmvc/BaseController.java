/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.lbkones.webmvc;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * base controller
 */
public class BaseController {

    /**
     * check params
     *
     * @param pageNo   page number
     * @param pageSize page size
     * @throws EasyException exception
     */
    public void checkPageParams(int pageNo, int pageSize) throws EasyException {
        if (pageNo <= 0) {
            throw new EasyException("Not Valid PageNo");
        }
        if (pageSize <= 0) {
            throw new EasyException("Not Valid PageSize");
        }
    }

    /**
     * get ip address in the http request
     *
     * @param request http servlet request
     * @return client ip address
     */
    public static String getClientIpAddress(HttpServletRequest request) {
        String clientIp = request.getHeader(SysConstant.HTTP_X_FORWARDED_FOR);

        if (StrUtil.isNotEmpty(clientIp) && !clientIp.equalsIgnoreCase(SysConstant.HTTP_HEADER_UNKNOWN)) {
            int index = clientIp.indexOf(SP.COMMA);
            if (index != -1) {
                return clientIp.substring(0, index);
            } else {
                return clientIp;
            }
        }

        clientIp = request.getHeader(SysConstant.HTTP_X_REAL_IP);
        if (StrUtil.isNotEmpty(clientIp) && !clientIp.equalsIgnoreCase(SysConstant.HTTP_HEADER_UNKNOWN)) {
            return clientIp;
        }

        return request.getRemoteAddr();
    }

    /**
     * success
     *
     * @return success result code
     */
    public EasyResult success() {
        return EasyResult.ok(null);
    }

    /**
     * success does not need to return data
     *
     * @param msg success message
     * @return success result code
     */
    public EasyResult success(String msg) {
        return EasyResult.parseFromI18n(msg);
    }


}
