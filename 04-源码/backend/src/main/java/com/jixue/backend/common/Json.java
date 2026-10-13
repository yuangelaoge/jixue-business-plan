package com.jixue.backend.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class Json {
    private static ObjectMapper OM;

    @Autowired
    public Json(ObjectMapper om) { OM = om; }

    public static String toStr(Object v) {
        if (v == null) return null;
        try { return OM.writeValueAsString(v); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    public static <T> T from(String s, Class<T> cls) {
        if (s == null) return null;
        try { return OM.readValue(s, cls); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    public static <T> T from(String s, TypeReference<T> ref) {
        if (s == null) return null;
        try { return OM.readValue(s, ref); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    public static ObjectMapper mapper() { return OM; }
}
