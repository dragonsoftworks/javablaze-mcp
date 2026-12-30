package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class UsedByTestsTest {

    private static final String REPO =
            "import org.springframework.data.jpa.repository.JpaRepository;\n";
    private static final String MAPPER = "import org.mapstruct.*;\n";

    private static String answer(Path root, String question) throws Exception {
        return new Grammar(TestsTest.project(root)).answer(question);
    }

    @Test
    void usersEndWithTheTests(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Ship.ship");
        assertTrue(r.contains("used_by (") && r.indexOf("tests (2)") > r.indexOf("used_by ("), r);
        assertTrue(r.endsWith("SubTest.java:3  a  [through setUp]\n"), r);
    }

    @Test
    void unusedTargetStillSaysItHasNoTest(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Ship.idle");
        assertTrue(r.contains("used_by (0)") && r.endsWith("tests (0)\n"), r);
    }

    @Test
    void templateOnlyMemberShowsTheSpec(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by PageComponent.go");
        assertTrue(r.endsWith("web/src/page.spec.ts:2  [through renderPage]\n"), r);
    }

    @Test
    void aMemberUsedByASubclassStillShowsTheSpecsOfItsClass(@TempDir Path root) throws Exception {
        TestsTest.project(root);
        Fixtures.write(
                root,
                "web/src/sub.component.ts",
                "import { PageComponent } from './page.component';\n"
                        + "export class SubComponent extends PageComponent {\n"
                        + "  run(): void { this.go(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/sub.spec.ts",
                "import { SubComponent } from './sub.component';\n"
                        + "it('runs', () => { new SubComponent().run(); });\n");
        String r = answer(root, "used_by PageComponent.go");
        assertTrue(r.contains("web/src/sub.spec.ts:2"), r);
        assertTrue(r.contains("web/src/page.spec.ts:2"), r);
    }

    @Test
    void testCodeAndLaterPagesHaveNoSection(@TempDir Path root) throws Exception {
        assertFalse(answer(root, "used_by ShipTest.send").contains("tests ("));
        assertFalse(answer(root, "used_by renderPage").contains("tests ("));
        Grammar g = new Grammar(TestsTest.project(root));
        String second = g.answer(new Grammar.Call(Tool.USED_BY, "Ship.ship", 0, 2));
        assertFalse(second.contains("tests ("), second);
    }

    @Test
    void aQualifiedJavaTypeFindsTheWebRowsOfItsSimpleName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/OrderDto.java",
                "package shop; public class OrderDto { private String id; public String getId() {"
                        + " return id; } }");
        Fixtures.write(
                root,
                "src/main/java/shop/OrderController.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController public class OrderController {\n"
                        + "  @GetMapping(\"/order\") public OrderDto get() { return new"
                        + " OrderDto(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{\"name\": \"w\", \"dependencies\": {\"@angular/core\": \"20\"}}");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "import { HttpClient } from '@angular/common/http';\n"
                        + "export interface OrderDto { id: string; }\n"
                        + "export class Api { constructor(private http: HttpClient) {}\n"
                        + "  getItem() { return this.http.get<OrderDto>('/order'); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(g.answer("used_by OrderDto"), g.answer("used_by shop.OrderDto"));
    }

    @Test
    void aDerivedQueryReadsWhatACollectionHoldsAndHasNoBody(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/User.java",
                "package p; import java.util.*;\n"
                    + "class User { List<Role> roles; Map<String, Group> groups; String mail; }\n"
                    + "class Role { String name; }\n"
                    + "class Group { String label; }");
        Fixtures.write(
                root,
                "src/main/java/p/UserRepo.java",
                "package p; import org.springframework.data.jpa.repository.*;\n"
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  java.util.List<User> findByRolesName(String n);\n"
                        + "  boolean existsByGroupsLabel(String l);\n"
                        + "  long countByRoles_NameOrderByGroups_LabelAsc(String n);\n"
                        + "  default User findByMail(String m) { return null; }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Role.name").contains("UserRepo.findByRolesName"));
        assertTrue(g.answer("used_by Group.label").contains("UserRepo.existsByGroupsLabel"));
        assertTrue(g.answer("used_by Role.name").contains("UserRepo.countByRoles_Name"));
        assertTrue(g.answer("used_by Group.label").contains("UserRepo.countByRoles_Name"));
        assertFalse(g.answer("used_by User.mail").contains("findByMail"));
    }

    @Test
    void aDerivedQueryUsesTheEntityFieldByName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Person.java",
                "package p; class Person { Long id; String email; String nick; Address address; }");
        Fixtures.write(
                root,
                "src/main/java/p/Address.java",
                "package p; class Address { String city; String country; }");
        Fixtures.write(
                root,
                "src/main/java/p/BaseRepo.java",
                "package p; import org.springframework.data.jpa.repository.*;\n"
                        + "interface BaseRepo<T, ID> extends JpaRepository<T, ID> {}");
        Fixtures.write(
                root,
                "src/main/java/p/PersonRepo.java",
                "package p; import org.springframework.data.jpa.repository.*;\n"
                    + "interface PersonRepo extends BaseRepo<Person, Long> {\n"
                    + "  java.util.Optional<Person> findByEmail(String e);\n"
                    + "  java.util.List<Person> findByAddressCity(String c);\n"
                    + "  long deleteByEmailAndAddressCountryOrderByEmailDesc(String e, String c);\n"
                    + "  @Query(\"select p from Person p where p.nick = :n\")"
                    + " java.util.List<Person> findByNick(String n);\n"
                    + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String email = g.answer("used_by Person.email");
        assertTrue(email.contains("PersonRepo.findByEmail(String)"), email);
        assertTrue(email.contains("[by name]"), email);
        assertTrue(
                email.contains("PersonRepo.deleteByEmailAndAddressCountryOrderByEmailDesc"), email);
        assertFalse(email.contains("findByNick"), email);
        String nick = g.answer("used_by Person.nick");
        assertFalse(nick.contains("findByNick"), nick);
        String address = g.answer("used_by Person.address");
        assertTrue(address.contains("PersonRepo.findByAddressCity(String)"), address);
        String city = g.answer("used_by Address.city");
        assertTrue(city.contains("PersonRepo.findByAddressCity(String)"), city);
        String country = g.answer("used_by Address.country");
        assertTrue(
                country.contains("PersonRepo.deleteByEmailAndAddressCountryOrderByEmailDesc"),
                country);
    }

    @Test
    void anInterfaceProjectionGetterUsesTheEntityFieldByName(@TempDir Path root) throws Exception {
        write(root, "b/Customer.java", "package b; class Customer { Long id; String email; }");
        write(
                root,
                "b/CustomerRepository.java",
                "package b; "
                        + REPO
                        + "interface CustomerRepository extends JpaRepository<Customer, Long> {\n"
                        + "  java.util.List<NameOnly> findNameOnlyByEmailContaining(String e);\n"
                        + "  interface NameOnly { String getEmail(); }\n"
                        + "}");
        String email = new Grammar(SourceIndex.build(root, 2)).answer("used_by Customer.email");
        assertTrue(email.contains("used_by (2)"), email);
        assertTrue(email.contains("findNameOnlyByEmailContaining"), email);
        assertTrue(email.contains("NameOnly.getEmail"), email);
    }

    @Test
    void nestedOpenAndRecordProjectionsUseTheirEntityFields(@TempDir Path root) throws Exception {
        write(
                root,
                "b/PlainOrder.java",
                "package b; class PlainOrder {\n"
                    + "  String code;\n"
                    + "  String status;\n"
                    + "  PlainCustomer customer;\n"
                    + "}\n"
                    + "class PlainCustomer { String email; String firstName; String lastName; }\n");
        write(
                root,
                "b/CustomerView.java",
                "package b; interface CustomerView { String getEmail(); }");
        write(
                root,
                "b/PlainOrderRepository.java",
                "package b; import org.springframework.beans.factory.annotation.Value;\n"
                        + REPO
                        + "interface PlainOrderRepository extends JpaRepository<PlainOrder, Long>"
                        + " {\n"
                        + "  java.util.List<DetailedOrderProj> findDetailedByStatus(String"
                        + " status);\n"
                        + "}\n"
                        + "interface DetailedOrderProj {\n"
                        + "  String getCode();\n"
                        + "  String getStatus();\n"
                        + "  CustomerView getCustomer();\n"
                        + "  @Value(\"#{target.customer.firstName + ' ' +"
                        + " target.customer.lastName}\")\n"
                        + "  String getCustomerFullName();\n"
                        + "}\n");
        write(
                root,
                "b/Invoice.java",
                "package b; class Invoice { String number; String currency; }");
        write(root, "b/InvoiceView.java", "package b; record InvoiceView(String number) {}");
        write(
                root,
                "b/InvoiceRepo.java",
                "package b; "
                        + REPO
                        + "interface InvoiceRepo extends JpaRepository<Invoice, Long> {\n"
                        + "  java.util.List<InvoiceView> findAllByCurrency(String currency);\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String email = g.answer("used_by PlainCustomer.email");
        assertTrue(email.contains("CustomerView.getEmail"), email);
        assertTrue(email.contains("[by name]"), email);
        String first = g.answer("used_by PlainCustomer.firstName");
        assertTrue(first.contains("getCustomerFullName"), first);
        assertTrue(first.contains("[by name]"), first);
        String number = g.answer("used_by Invoice.number");
        assertTrue(number.contains("InvoiceView"), number);
        assertTrue(number.contains("[by name]"), number);
    }

    @Test
    void mappingAnnotationsNameTheFieldsTheyMap(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Person.java",
                "package p; class Person { String nick; Address address; }");
        Fixtures.write(
                root, "src/main/java/p/Address.java", "package p; class Address { String city; }");
        Fixtures.write(
                root,
                "src/main/java/p/PersonDto.java",
                "package p; class PersonDto { String alias; String city; }");
        Fixtures.write(
                root,
                "src/main/java/p/PersonMapper.java",
                "package p; import org.mapstruct.*;\n"
                        + "@Mapper interface PersonMapper {\n"
                        + "  @Mapping(source = \"nick\", target = \"alias\")\n"
                        + "  @Mapping(source = \"address.city\", target = \"city\")\n"
                        + "  PersonDto toDto(Person p);\n"
                        + "  @Mappings({@Mapping(source = \"nick\", target = \"alias\")})\n"
                        + "  PersonDto viaMappings(Person p);\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String nick = g.answer("used_by Person.nick");
        assertTrue(nick.contains("PersonMapper.toDto(Person)"), nick);
        assertTrue(nick.contains("PersonMapper.viaMappings(Person)"), nick);
        assertTrue(nick.contains("[by name]"), nick);
        String alias = g.answer("used_by PersonDto.alias");
        assertTrue(alias.contains("PersonMapper.toDto(Person)"), alias);
        assertTrue(alias.contains("PersonMapper.viaMappings(Person)"), alias);
        assertTrue(g.answer("used_by Person.address").contains("PersonMapper.toDto(Person)"));
        assertTrue(g.answer("used_by Address.city").contains("PersonMapper.toDto(Person)"));
        assertTrue(g.answer("used_by PersonDto.city").contains("PersonMapper.toDto(Person)"));
    }

    @Test
    void anInverseMappingIsInheritedFromTheNamedMethod(@TempDir Path root) throws Exception {
        write(root, "b/Customer.java", "package b; class Customer { String email; String phone; }");
        write(
                root,
                "b/OrderEntity.java",
                "package b; class OrderEntity { Long id; String email; Customer customer; }");
        write(
                root,
                "b/OrderView.java",
                "package b; class OrderView { Long id; String email; String customerEmail; }");
        write(
                root,
                "b/OrderMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface OrderMapper {\n"
                        + "  @Mapping(target = \"customerEmail\", source = \"customer.email\")\n"
                        + "  OrderView toView(OrderEntity entity);\n"
                        + "  @InheritInverseConfiguration(name = \"toView\")\n"
                        + "  OrderEntity toEntity(OrderView view);\n"
                        + "}");
        assertUsers(
                root, "b.OrderView.customerEmail", "OrderMapper.toView", "OrderMapper.toEntity");
        assertUsers(root, "b.Customer.email", "OrderMapper.toView", "OrderMapper.toEntity");
        assertUsers(root, "b.OrderEntity.customer", "OrderMapper.toView", "OrderMapper.toEntity");
    }

    @Test
    void aConfigurationIsInheritedAndExpressionsUseTheirHelpers(@TempDir Path root)
            throws Exception {
        write(
                root,
                "b/PersonEntity.java",
                "package b; class PersonEntity { String givenName; String phone; String nickname;"
                        + " }");
        write(
                root,
                "b/PersonDto.java",
                "package b; class PersonDto { String firstName; String contactPhone; String"
                        + " displayTag; }");
        write(
                root,
                "b/NameFormatter.java",
                "package b; class NameFormatter { static String tag(String v) { return v; } }");
        write(
                root,
                "b/PersonMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface PersonMapper {\n"
                        + "  @Mapping(target = \"firstName\", source = \"givenName\")\n"
                        + "  @Mapping(target = \"contactPhone\", source = \"phone\")\n"
                        + "  @Mapping(target = \"displayTag\", expression ="
                        + " \"java(NameFormatter.tag(entity.nickname))\")\n"
                        + "  PersonDto toDto(PersonEntity entity);\n"
                        + "  @InheritConfiguration(name = \"toDto\")\n"
                        + "  void updateDto(PersonEntity entity, @MappingTarget PersonDto dto);\n"
                        + "}");
        assertUsers(
                root, "b.PersonEntity.givenName", "PersonMapper.toDto", "PersonMapper.updateDto");
        assertUsers(root, "b.PersonEntity.phone", "PersonMapper.toDto", "PersonMapper.updateDto");
        assertUsers(
                root, "b.PersonDto.contactPhone", "PersonMapper.toDto", "PersonMapper.updateDto");
        assertUsers(
                root, "b.PersonEntity.nickname", "PersonMapper.toDto", "PersonMapper.updateDto");
        assertUsers(root, "b.NameFormatter.tag", "PersonMapper.toDto", "PersonMapper.updateDto");
    }

    @Test
    void equalPropertyNamesMapWithoutAnAnnotation(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Person.java",
                "package p; class Person { String email; String login; String secret; }");
        Fixtures.write(
                root,
                "src/main/java/p/PersonDto.java",
                "package p; class PersonDto { String email; String secret; }");
        Fixtures.write(
                root,
                "src/main/java/p/PersonMapper.java",
                "package p; import org.mapstruct.*;\n"
                        + "@Mapper interface PersonMapper {\n"
                        + "  @Mapping(source = \"login\", target = \"email\")\n"
                        + "  @Mapping(target = \"secret\", ignore = true)\n"
                        + "  PersonDto toDto(Person p);\n"
                        + "  PersonDto plain(Person p);\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String plainEmail = g.answer("used_by Person.email");
        assertTrue(plainEmail.contains("PersonMapper.plain(Person)"), plainEmail);
        assertFalse(plainEmail.contains("PersonMapper.toDto(Person)"), plainEmail);
        String plainDto = g.answer("used_by PersonDto.email");
        assertTrue(plainDto.contains("PersonMapper.plain(Person)"), plainDto);
        assertTrue(plainDto.contains("PersonMapper.toDto(Person)"), plainDto);
        assertTrue(g.answer("used_by Person.login").contains("PersonMapper.toDto(Person)"));
        String secret = g.answer("used_by Person.secret");
        assertTrue(secret.contains("PersonMapper.plain(Person)"), secret);
        assertFalse(secret.contains("PersonMapper.toDto(Person)"), secret);
        String dtoSecret = g.answer("used_by PersonDto.secret");
        assertTrue(dtoSecret.contains("PersonMapper.plain(Person)"), dtoSecret);
        assertFalse(dtoSecret.contains("PersonMapper.toDto(Person)"), dtoSecret);
    }

    private static void write(Path root, String path, String text) throws Exception {
        Fixtures.write(root, "src/main/java/" + path, text);
    }

    private static void assertUsers(Path root, String field, String... users) throws Exception {
        String r = new Grammar(SourceIndex.build(root, 2)).answer("used_by " + field);
        for (String user : users) {
            assertTrue(r.contains(user), user + " missing:\n" + r);
        }
        assertTrue(r.contains("used_by (" + users.length + ")"), r);
    }

    private static void twoUsers(Path root) throws Exception {
        write(root, "a/User.java", "package a; public class User { String email; }");
        write(root, "b/User.java", "package b; public class User { String email; }");
        write(root, "b/UserDto.java", "package b; public class UserDto { String email; }");
    }

    @Test
    void aNameMeansTheTypeOfItsOwnPackage(@TempDir Path root) throws Exception {
        twoUsers(root);
        write(
                root,
                "b/UserRepo.java",
                "package b; "
                        + REPO
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  User findByEmail(String e);\n}");
        write(
                root,
                "b/UserMapper.java",
                "package b; " + MAPPER + "@Mapper interface UserMapper { UserDto toDto(User u); }");
        assertUsers(root, "b.User.email", "UserRepo.findByEmail", "UserMapper.toDto");
        assertUsers(root, "a.User.email");
    }

    @Test
    void aNameMeansTheTypeTheFileImports(@TempDir Path root) throws Exception {
        twoUsers(root);
        write(
                root,
                "c/UserRepo.java",
                "package c; import b.*; "
                        + REPO
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  User findByEmail(String e);\n}");
        write(
                root,
                "c/UserMapper.java",
                "package c; import b.UserDto; "
                        + MAPPER
                        + "@Mapper interface UserMapper { UserDto toDto(b.User u); }");
        assertUsers(root, "b.User.email", "UserRepo.findByEmail", "UserMapper.toDto");
        assertUsers(root, "a.User.email");
    }

    @Test
    void aNestedTypeIsNamedThroughItsOuterType(@TempDir Path root) throws Exception {
        write(
                root,
                "a/Other.java",
                "package a; public class Other { static class Home { String city; } }");
        write(
                root,
                "b/Town.java",
                "package b; public class Town { Home home;\n"
                        + "  public static class Home { String city; } }");
        write(
                root,
                "b/TownDto.java",
                "package b; public class TownDto {\n  public static class Home { String city; } }");
        write(
                root,
                "c/TownRepo.java",
                "package c; import b.Town; "
                        + REPO
                        + "interface TownRepo extends JpaRepository<Town, Long> {\n"
                        + "  Town findByHomeCity(String c);\n}");
        write(
                root,
                "c/TownMapper.java",
                "package c; import b.*; "
                        + MAPPER
                        + "@Mapper interface TownMapper { TownDto.Home toDto(Town.Home h); }");
        assertUsers(root, "Town.Home.city", "TownRepo.findByHomeCity", "TownMapper.toDto");
        assertUsers(root, "TownDto.Home.city", "TownMapper.toDto");
        assertUsers(root, "Other.Home.city");
    }

    @Test
    void aNameTwoImportsBringGivesNoRow(@TempDir Path root) throws Exception {
        twoUsers(root);
        write(
                root,
                "c/UserRepo.java",
                "package c; import a.*; import b.*; "
                        + REPO
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  User findByEmail(String e);\n}");
        assertUsers(root, "a.User.email");
        assertUsers(root, "b.User.email");
    }

    @Test
    void anotherLibrarysMapperMapsNothing(@TempDir Path root) throws Exception {
        write(root, "b/User.java", "package b; class User { String email; }");
        write(root, "b/UserDto.java", "package b; class UserDto { String email; }");
        write(
                root,
                "b/UserMapper.java",
                "package b; import org.apache.ibatis.annotations.Mapper;\n"
                        + "@Mapper interface UserMapper { UserDto select(User u); }");
        assertUsers(root, "b.User.email");
    }

    /** User inherits its code over two levels, the type of its key as a type argument. */
    private static void inheritedCode(Path root) throws Exception {
        write(
                root,
                "a/BaseEntity.java",
                "package a; public class BaseEntity<K> { K key; String code; }");
        write(
                root,
                "a/Audited.java",
                "package a; public class Audited<I> extends BaseEntity<I> { String author; }");
        write(root, "a/UserKey.java", "package a; public class UserKey { String number; }");
        write(
                root,
                "b/User.java",
                "package b; import a.*; public class User extends Audited<UserKey> {}");
    }

    @Test
    void aDerivedQueryReadsInheritedFields(@TempDir Path root) throws Exception {
        inheritedCode(root);
        write(
                root,
                "b/UserRepo.java",
                "package b; "
                        + REPO
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  User findByCode(String c);\n"
                        + "  User findByKeyNumberOrderByAuthor(String n);\n}");
        assertUsers(root, "BaseEntity.code", "UserRepo.findByCode");
        assertUsers(root, "Audited.author", "UserRepo.findByKeyNumberOrderByAuthor");
        assertUsers(root, "BaseEntity.key", "UserRepo.findByKeyNumberOrderByAuthor");
        assertUsers(root, "UserKey.number", "UserRepo.findByKeyNumberOrderByAuthor");
    }

    @Test
    void aMapperMapsInheritedFieldsOfLombokAndRecordDtos(@TempDir Path root) throws Exception {
        inheritedCode(root);
        write(
                root,
                "b/BaseDto.java",
                "package b; @lombok.Data class BaseDto { private String code; }");
        write(
                root,
                "b/UserDto.java",
                "package b; @lombok.Data class UserDto extends BaseDto { private String no; }");
        write(root, "b/UserRow.java", "package b; record UserRow(String code, String author) {}");
        write(
                root,
                "b/UserMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface UserMapper {\n"
                        + "  @Mapping(target = \"no\", source = \"key.number\")\n"
                        + "  UserDto toDto(User u);\n"
                        + "  UserRow toRow(User u);\n}");
        assertUsers(root, "BaseEntity.code", "UserMapper.toDto", "UserMapper.toRow");
        assertUsers(root, "BaseDto.code", "UserMapper.toDto");
        assertUsers(root, "UserRow.code", "UserMapper.toRow");
        assertUsers(root, "UserRow.author", "UserMapper.toRow");
        assertUsers(root, "Audited.author", "UserMapper.toRow");
        assertUsers(root, "UserKey.number", "UserMapper.toDto");
    }

    @Test
    void aFieldHidesTheInheritedOneOfItsName(@TempDir Path root) throws Exception {
        write(root, "b/Base.java", "package b; class Base { String email; }");
        write(root, "b/User.java", "package b; class User extends Base { String email; }");
        write(
                root,
                "b/UserRepo.java",
                "package b; "
                        + REPO
                        + "interface UserRepo extends JpaRepository<User, Long> {\n"
                        + "  User findByEmail(String e);\n}");
        write(
                root,
                "b/UserMapper.java",
                "package b; " + MAPPER + "@Mapper interface UserMapper { User copy(User u); }");
        assertUsers(root, "User.email", "UserRepo.findByEmail", "UserMapper.copy");
        assertUsers(root, "Base.email");
    }

    @Test
    void aMapperHasTheMethodsOfItsSuperInterface(@TempDir Path root) throws Exception {
        twoUsers(root);
        write(
                root,
                "c/EntityMapper.java",
                "package c; public interface EntityMapper<D, E> {\n"
                        + "  D toDto(E e);\n"
                        + "  E toEntity(D d);\n"
                        + "  default D twice(E e) { return toDto(e); }\n}");
        write(
                root,
                "b/UserMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface UserMapper extends c.EntityMapper<UserDto, User> {\n"
                        + "  @Mapping(target = \"email\", ignore = true)\n"
                        + "  User toEntity(UserDto d);\n}");
        assertUsers(root, "b.User.email", "EntityMapper.toDto");
        assertUsers(root, "UserDto.email", "EntityMapper.toDto");
        assertUsers(root, "a.User.email");
    }

    @Test
    void aMappingTargetIsWrittenFromTheOtherParameters(@TempDir Path root) throws Exception {
        write(root, "b/Base.java", "package b; class Base { String phone; }");
        write(root, "b/User.java", "package b; class User extends Base { String nick; }");
        write(root, "b/UserDto.java", "package b; record UserDto(String phone, String nick) {}");
        write(
                root,
                "b/UserMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface UserMapper {\n"
                        + "  UserDto toDto(User u);\n"
                        + "  void update(UserDto d, @MappingTarget User u);\n"
                        + "  @Mapping(target = \"nick\", ignore = true)\n"
                        + "  User into(@MappingTarget User u, UserDto d, @Context UserDto old);\n"
                        + "}");
        String[] phone = {"UserMapper.toDto", "UserMapper.update", "UserMapper.into"};
        assertUsers(root, "Base.phone", phone);
        assertUsers(root, "UserDto.phone", phone);
        assertUsers(root, "User.nick", "UserMapper.toDto", "UserMapper.update");
        assertUsers(root, "UserDto.nick", "UserMapper.toDto", "UserMapper.update");
    }

    @Test
    void aMapperMapsTheElementsOfACollection(@TempDir Path root) throws Exception {
        write(root, "b/Order.java", "package b; class Order { String email; }");
        write(root, "b/OrderView.java", "package b; class OrderView { String email; }");
        write(
                root,
                "b/OrderViewMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface OrderViewMapper {\n"
                        + "  OrderView toView(Order o);\n"
                        + "  java.util.List<OrderView> toViews(java.util.List<Order> os);\n"
                        + "  java.util.Map<String, OrderView> toMap(java.util.Map<String, Order>"
                        + " os);\n"
                        + "}");
        assertUsers(
                root,
                "b.Order.email",
                "OrderViewMapper.toView",
                "OrderViewMapper.toViews",
                "OrderViewMapper.toMap");
        assertUsers(
                root,
                "b.OrderView.email",
                "OrderViewMapper.toView",
                "OrderViewMapper.toViews",
                "OrderViewMapper.toMap");
    }

    @Test
    void aMapperReadsEachOfItsSources(@TempDir Path root) throws Exception {
        write(root, "b/User.java", "package b; class User { String email; Home home; }");
        write(root, "b/Home.java", "package b; class Home { String city; String zip; }");
        write(
                root,
                "b/UserDto.java",
                "package b; class UserDto { String email; String city; String code; String tag; }");
        write(
                root,
                "b/UserMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface UserMapper {\n"
                        + "  @Mapping(target = \"code\", source = \"h.zip\")\n"
                        + "  UserDto toDto(User u, Home h, String tag);\n"
                        + "  @Mapping(target = \"code\", source = \"u.home.zip\")\n"
                        + "  UserDto one(User u);\n}");
        assertUsers(root, "User.email", "UserMapper.toDto", "UserMapper.one");
        assertUsers(root, "Home.city", "UserMapper.toDto");
        assertUsers(root, "Home.zip", "UserMapper.toDto", "UserMapper.one");
        assertUsers(root, "User.home", "UserMapper.one");
        assertUsers(root, "UserDto.city", "UserMapper.toDto");
        assertUsers(root, "UserDto.code", "UserMapper.toDto", "UserMapper.one");
        assertUsers(root, "UserDto.tag", "UserMapper.toDto");
    }
}
