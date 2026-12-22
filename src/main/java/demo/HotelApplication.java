package demo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication @RestController @RequestMapping("/api")
public class HotelApplication {
 private static final Map<String,List<String>> FIELDS=Map.of(
  "hotels",List.of("name","city","address","stars","phone","description"),
  "rooms",List.of("hotel_id","room_type","price","capacity","quantity","status"),
  "bookings",List.of("room_id","guest","contact","guests","checkin_on","checkout_on"),
  "favorites",List.of("hotel_id","visitor"),
  "reviews",List.of("hotel_id","reviewer","rating","content")
 );
 private final JdbcTemplate db;
 public HotelApplication(JdbcTemplate db){this.db=db;}
 public static void main(String[] args){SpringApplication.run(HotelApplication.class,args);}
 @GetMapping("/{module}") List<Map<String,Object>> list(@PathVariable String module){
  if(module.equals("stays"))return db.queryForList("SELECT s.*,b.guest,b.room_id FROM stays s JOIN bookings b ON b.id=s.booking_id ORDER BY s.id DESC");
  fields(module);return db.queryForList("SELECT * FROM "+module+" ORDER BY id DESC");
 }
 @PostMapping("/{module}") @ResponseStatus(HttpStatus.CREATED) @Transactional
 void create(@PathVariable String module,@RequestBody Map<String,Object> input){
  if(module.equals("bookings")){createBooking(input);return;}
  if(module.equals("stays"))throw error(HttpStatus.METHOD_NOT_ALLOWED,"请从订单操作办理入住或退房");
  insert(module,input);
 }
 private void insert(String module,Map<String,Object> input){List<String> cols=fields(module);List<Object> args=new ArrayList<>();for(String col:cols)args.add(validate(col,input.get(col)));
  db.update("INSERT INTO "+module+" ("+String.join(",",cols)+") VALUES ("+String.join(",",Collections.nCopies(cols.size(),"?"))+")",args.toArray());}
 @PutMapping("/{module}/{id}") void edit(@PathVariable String module,@PathVariable long id,@RequestBody Map<String,Object> input){
  if(!List.of("hotels","rooms").contains(module))throw error(HttpStatus.METHOD_NOT_ALLOWED,"收藏、订单、入住及评价保留历史记录");
  List<String> cols=fields(module);List<Object> args=new ArrayList<>();for(String col:cols)args.add(validate(col,input.get(col)));args.add(id);
  String set=String.join(",",cols.stream().map(c->c+"=?").toList());if(db.update("UPDATE "+module+" SET "+set+" WHERE id=?",args.toArray())==0)throw error(HttpStatus.NOT_FOUND,"记录不存在");
 }
 @DeleteMapping("/{module}/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(@PathVariable String module,@PathVariable long id){
  if(!List.of("hotels","rooms","favorites").contains(module))throw error(HttpStatus.METHOD_NOT_ALLOWED,"订单、入住及评价保留历史记录");
  if(db.update("DELETE FROM "+module+" WHERE id=?",id)==0)throw error(HttpStatus.NOT_FOUND,"记录不存在");
 }
 @PostMapping("/bookings/{id}/checkin") @Transactional void checkin(@PathVariable long id){
  Map<String,Object> b=booking(id);int changed=db.update("UPDATE bookings SET status='入住中' WHERE id=? AND status='待入住'",id);if(changed==0)throw error(HttpStatus.CONFLICT,"该订单当前不能办理入住");
  db.update("INSERT INTO stays(booking_id,checked_in_on) VALUES(?,?)",id,LocalDate.now());
 }
 @PostMapping("/bookings/{id}/checkout") @Transactional void checkout(@PathVariable long id){
  booking(id);int changed=db.update("UPDATE stays SET checked_out_on=? WHERE booking_id=? AND checked_out_on IS NULL",LocalDate.now(),id);if(changed==0)throw error(HttpStatus.CONFLICT,"请先办理入住，或该订单已退房");
  db.update("UPDATE bookings SET status='已退房' WHERE id=?",id);
 }
 private Map<String,Object> booking(long id){try{return db.queryForMap("SELECT * FROM bookings WHERE id=?",id);}catch(Exception e){throw error(HttpStatus.NOT_FOUND,"订单不存在");}}
 private void createBooking(Map<String,Object> input){
  long roomId=identifier(input.get("room_id"));String guest=text(input.get("guest"),80),contact=text(input.get("contact"),80);int guests=integer(input.get("guests"),1,20);
  LocalDate start=date(input.get("checkin_on")),end=date(input.get("checkout_on"));if(!end.isAfter(start))throw error(HttpStatus.BAD_REQUEST,"退房日期必须晚于入住日期");
  Map<String,Object> room;try{room=db.queryForMap("SELECT * FROM rooms WHERE id=?",roomId);}catch(Exception e){throw error(HttpStatus.BAD_REQUEST,"客房不存在");}
  if(!"可预订".equals(room.get("status")))throw error(HttpStatus.CONFLICT,"客房当前不可预订");if(guests>((Number)room.get("capacity")).intValue())throw error(HttpStatus.BAD_REQUEST,"入住人数超过房间容量");
  Integer booked=db.queryForObject("SELECT COUNT(*) FROM bookings WHERE room_id=? AND status IN ('待入住','入住中') AND checkin_on<? AND checkout_on>?",Integer.class,roomId,end,start);
  if(booked>=((Number)room.get("quantity")).intValue())throw error(HttpStatus.CONFLICT,"该日期房间已订满");
  long nights=ChronoUnit.DAYS.between(start,end);BigDecimal amount=((BigDecimal)room.get("price")).multiply(BigDecimal.valueOf(nights));
  db.update("INSERT INTO bookings(room_id,guest,contact,guests,checkin_on,checkout_on,amount,status) VALUES(?,?,?,?,?,?,?,'待入住')",roomId,guest,contact,guests,start,end,amount);
 }
 private List<String> fields(String module){List<String> cols=FIELDS.get(module);if(cols==null)throw error(HttpStatus.NOT_FOUND,"模块不存在");return cols;}
 private Object validate(String col,Object v){
  if(col.endsWith("_id"))return identifier(v);
  if(col.endsWith("_on"))return date(v);
  if(List.of("stars","capacity","quantity","guests","rating").contains(col)){int n=integer(v,0,10000);if(col.equals("stars")&&(n<1||n>5)||col.equals("rating")&&(n<1||n>5)||List.of("capacity","quantity","guests").contains(col)&&n<1)throw error(HttpStatus.BAD_REQUEST,"数值超出有效范围");return n;}
  if(col.equals("price")){try{BigDecimal n=new BigDecimal(String.valueOf(v));if(n.signum()>=0&&n.scale()<=2)return n;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"房价必须为非负金额且最多两位小数");}
  int max=switch(col){case "description","content"->1500;case "address"->200;case "name"->150;default->100;};return text(v,max);
 }
 private long identifier(Object v){try{long id=Long.parseLong(String.valueOf(v));if(id>0)return id;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"请选择有效关联记录");}
 private int integer(Object v,int min,int max){try{int n=Integer.parseInt(String.valueOf(v));if(n>=min&&n<=max)return n;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"请输入有效整数");}
 private LocalDate date(Object v){try{return LocalDate.parse(String.valueOf(v));}catch(DateTimeParseException e){throw error(HttpStatus.BAD_REQUEST,"日期格式无效");}}
 private String text(Object v,int max){if(v instanceof String s&&!s.isBlank()&&s.strip().length()<=max)return s.strip();throw error(HttpStatus.BAD_REQUEST,"必填文本为空或长度超限");}
 private ResponseStatusException error(HttpStatus s,String m){return new ResponseStatusException(s,m);}
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> problem(ResponseStatusException e){return ResponseEntity.status(e.getStatus()).body(Map.of("error",e.getReason()));}
 @ExceptionHandler(DataIntegrityViolationException.class) @ResponseStatus(HttpStatus.CONFLICT) Map<String,String> conflict(){return Map.of("error","记录重复、关联无效或仍被其他记录引用");}
}
