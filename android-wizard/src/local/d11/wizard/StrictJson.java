package local.d11.wizard;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Strict, bounded JSON using Gson's lexer; duplicate fields are rejected. */
public final class StrictJson {
 private static final Gson GSON=new GsonBuilder().disableHtmlEscaping().create();
 private StrictJson(){}
 public static Object read(byte[] bytes)throws IOException{
  JsonReader r=new JsonReader(new InputStreamReader(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8));r.setStrictness(Strictness.STRICT);
  Object value=value(r,0);if(r.peek()!=JsonToken.END_DOCUMENT)throw new IOException("Extra JSON data");return value;
 }
 private static Object value(JsonReader r,int depth)throws IOException{
  if(depth>32)throw new IOException("JSON nesting is too deep");
  switch(r.peek()){
   case BEGIN_OBJECT:Map<String,Object> m=new LinkedHashMap<>();r.beginObject();while(r.hasNext()){String k=r.nextName();if(m.containsKey(k))throw new IOException("Duplicate JSON field");m.put(k,value(r,depth+1));}r.endObject();return m;
   case BEGIN_ARRAY:List<Object> a=new ArrayList<>();r.beginArray();while(r.hasNext()){if(a.size()>10000)throw new IOException("JSON array too large");a.add(value(r,depth+1));}r.endArray();return a;
   case STRING:return r.nextString();
   case NUMBER:try{return new BigDecimal(r.nextString());}catch(NumberFormatException e){throw new IOException("Invalid number",e);}
   case BOOLEAN:return r.nextBoolean();
   case NULL:r.nextNull();return null;
   default:throw new IOException("Unexpected JSON token");
  }
 }
 public static byte[] bytes(Object o){return GSON.toJson(o).getBytes(StandardCharsets.UTF_8);}
 @SuppressWarnings("unchecked") public static Map<String,Object> object(Object o)throws IOException{if(!(o instanceof Map))throw new IOException("Expected a JSON object");return (Map<String,Object>)o;}
 @SuppressWarnings("unchecked") public static List<Object> list(Object o)throws IOException{if(!(o instanceof List))throw new IOException("Expected a JSON array");return (List<Object>)o;}
 public static int number(Object o)throws IOException{try{if(!(o instanceof BigDecimal))throw new IOException("Expected an integer");return ((BigDecimal)o).intValueExact();}catch(ArithmeticException e){throw new IOException("Invalid integer",e);}}
 public static String string(Object o)throws IOException{if(!(o instanceof String))throw new IOException("Expected text");return (String)o;}
}
