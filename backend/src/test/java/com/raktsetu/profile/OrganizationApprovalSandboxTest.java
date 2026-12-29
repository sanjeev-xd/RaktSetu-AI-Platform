package com.raktsetu.profile;

import com.jayway.jsonpath.JsonPath;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.direct-signup=true",
    "spring.datasource.url=jdbc:h2:mem:orgApproval22;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("pilot")
@AutoConfigureMockMvc(printOnlyOnFailure=false, print=org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
class OrganizationApprovalSandboxTest {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired UserNotificationRepository notifications;
    @Autowired JwtService jwt;

    private User account(UserRole role, String suffix) {
        User user = new User("Sandbox "+suffix, suffix+"@example.test", "+15550100"+suffix,
                "unused", role);
        user.markVerified();
        return users.saveAndFlush(user);
    }

    private String bearer(User u) {
        return "Bearer "+jwt.createAccessToken(new LoginResponse("SUCCESS","Login successful",
                u.getId(),u.getName(),u.getEmail(),u.getRole(),u.isVerified()),1);
    }

    @ParameterizedTest
    @CsvSource({"HOSPITAL,hospitals,hospitalName,101","BLOOD_BANK,blood-banks,name,102"})
    void approval(UserRole role,String path,String field,String suffix) throws Exception {
        User owner=account(role,suffix);
        String admin=bearer(account(UserRole.ADMIN,"9"+suffix));
        String auth=bearer(owner);
        String me="/api/"+path+"/me";
        String body="""
            {"%s":"Sandbox %s","registrationNumber":"TEST-%s","address":"10 Sample Road",
             "city":"Pune","latitude":18.52,"longitude":73.85}
            """.formatted(field,path,suffix);
        String result=mvc.perform(post(me).header("Authorization",auth).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String id=JsonPath.read(result,"$.id");
        String verify="/api/admin/"+path+"/"+id+"/verify";
        String valid="{\"documentNumber\":\"TEST-"+suffix+"\"}";
        long before=notifications.countByRecipient_IdAndReadFalse(owner.getId());
        mvc.perform(put(verify).header("Authorization",auth).contentType("application/json").content(valid))
                .andExpect(status().isForbidden());
        for(String invalid:new String[]{"{}", "{\"documentNumber\":\"WRONG\"}"}) {
            mvc.perform(put(verify).header("Authorization",admin).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(me).header("Authorization",auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
        assertEquals(before, notifications.countByRecipient_IdAndReadFalse(owner.getId()));
        mvc.perform(put(verify).header("Authorization",admin).contentType("application/json").content(valid))
                .andExpect(status().isOk());
        mvc.perform(get(me).header("Authorization",auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("APPROVED"));
        assertEquals(before+1, notifications.countByRecipient_IdAndReadFalse(owner.getId()));
    }
}
