package io.github.lbkones.nacos.pure;

public class CloudPropertiesRefreshHolder {

    public static volatile CloudPropertiesRefresh cloudPropertiesRefresh;

    public void setPropertiesRefresh(CloudPropertiesRefresh cloudPropertiesRefresh) {
        CloudPropertiesRefreshHolder.cloudPropertiesRefresh = cloudPropertiesRefresh;
    }
}
