package com.jrl.store;

import com.jrl.store.impl.InMemoryKeyValueStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** 单元/上下文测试使用内存实现，生产环境走 MySQL（StoreConfig 在 test profile 下不生效）。 */
@Configuration
@Profile("test")
public class TestStoreConfig {

    @Bean
    public KeyValueStore keyValueStore() {
        return new InMemoryKeyValueStore();
    }
}
