package com.raktsetu.service;

import com.raktsetu.dto.admin.*;
import com.raktsetu.entity.*;
import com.raktsetu.enums.*;
import com.raktsetu.repository.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

@Service
public class AdminPlatformService {
    private final UserRepository users; private final DonorProfileRepository donors;
    private final HospitalProfileRepository hospitals; private final BloodBankProfileRepository banks;
    private final BloodRequestRepository requests; private final DonorContactRequestRepository contacts;
    private final HospitalProfileService hospitalService; private final BloodBankProfileService bankService;
    private final AdminAuditService audit;
    private final NotificationService notificationService;
    private final AccountSessionService sessions;
    public AdminPlatformService(UserRepository users, DonorProfileRepository donors,
        HospitalProfileRepository hospitals, BloodBankProfileRepository banks, BloodRequestRepository requests,
        DonorContactRequestRepository contacts, HospitalProfileService hospitalService,
        BloodBankProfileService bankService, AdminAuditService audit, NotificationService notificationService,
        AccountSessionService sessions) {
        this.sessions = sessions;
        this.users=users; this.donors=donors; this.hospitals=hospitals; this.banks=banks;
        this.requests=requests; this.contacts=contacts; this.hospitalService=hospitalService;
        this.bankService=bankService; this.audit=audit; this.notificationService=notificationService;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> dashboard() {
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("totalDonors",users.countByRole(UserRole.DONOR)); m.put("totalHospitals",users.countByRole(UserRole.HOSPITAL));
        m.put("totalBloodBanks",users.countByRole(UserRole.BLOOD_BANK)); m.put("totalBloodRequests",requests.count());
        m.put("pendingRequests",requests.countByStatus(BloodRequestStatus.CREATED));
        m.put("completedDonations",contacts.countByStatus(DonorContactStatus.COMPLETED));
        m.put("availableDonors",donors.countByAvailability(DonorAvailability.AVAILABLE));
        m.put("unavailableDonors",donors.countByAvailability(DonorAvailability.UNAVAILABLE));
        m.put("pendingHospitalVerifications",hospitals.countByVerificationStatus(VerificationStatus.PENDING));
        m.put("pendingBloodBankVerifications",banks.countByVerificationStatus(VerificationStatus.PENDING));
        m.put("recentActivities",audit.list(0,10,null,null,null).content());
        return m;
    }

    @Transactional(readOnly=true)
    public AdminPageResponse<AdminUserResponse> users(String search,String role,String status,int page,int size) {
        PageRequest pageable=PageRequest.of(Math.max(0,page),Math.min(Math.max(size,1),100),Sort.by(Sort.Direction.DESC,"createdAt"));
        Specification<User> spec=Specification.where(null);
        if(search!=null&&!search.isBlank()) {
            String normalized=search.trim().toLowerCase(Locale.ROOT);
            String pattern="%"+normalized+"%";
            UUID exactId=null;
            try { exactId=UUID.fromString(search.trim()); } catch (IllegalArgumentException ignored) { /* Text search remains valid for non-UUID terms. */ }
            UUID parsedId=exactId;
            spec=spec.and((root,query,criteria)->{
                var textMatch=criteria.or(
                        criteria.like(criteria.lower(root.get("name")),pattern),
                        criteria.like(criteria.lower(root.get("email")),pattern));
                return parsedId==null?textMatch:criteria.or(textMatch,criteria.equal(root.get("id"),parsedId));
            });
        }
        if(role!=null&&!role.isBlank()) { UserRole parsed=parse(UserRole.class,role,"role"); spec=spec.and((r,x,b)->b.equal(r.get("role"),parsed)); }
        if(status!=null&&!status.isBlank()) { boolean enabled=switch(status.toUpperCase(Locale.ROOT)){case "ACTIVE","ENABLED"->true;case "INACTIVE","DISABLED"->false;default->throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"status must be ACTIVE or INACTIVE");}; spec=spec.and((r,x,b)->b.equal(r.get("enabled"),enabled)); }
        Page<User> found=users.findAll(spec,pageable);
        return page(found, u->new AdminUserResponse(u.getId(),u.getName(),u.getEmail(),u.getRole(),u.isEnabled(),u.isVerified(),u.getCreatedAt()));
    }

    @Transactional
    public AdminUserResponse setEnabled(UUID userId,String adminEmail,AccountStatusRequest input) {
        boolean enabled=Boolean.TRUE.equals(input.enabled());
        UserRole role = users.findRoleById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        User target;
        if (role == UserRole.ADMIN) {
            var administrators = users.findAllByRoleForUpdate(UserRole.ADMIN);
            if (!users.existsByEmailAndRoleAndEnabledTrue(adminEmail.toLowerCase(Locale.ROOT), UserRole.ADMIN))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An enabled administrator is required");
            target = administrators.stream().filter(admin -> admin.getId().equals(userId)).findFirst().orElseThrow();
            if (!enabled) {
                if (target.getEmail().equalsIgnoreCase(adminEmail))
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"Administrators cannot disable their own account");
                if (users.countByRoleAndEnabled(UserRole.ADMIN, true) <= 1)
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"Cannot disable the last enabled administrator");
            }
        } else {
            target = users.findByIdForNotificationUpdate(userId).orElseThrow();
        }
        if (enabled && sessions.isDeletionRestricted(userId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account recovery is required");
        if (target.isEnabled() && !enabled) sessions.invalidate(userId);
        target.setEnabled(enabled); users.saveAndFlush(target);
        audit.record(adminEmail,enabled?"USER_ACTIVATED":"USER_DEACTIVATED","USER",target.getId().toString(),"SUCCESS",clean(input.reason()),"role="+target.getRole());
        return new AdminUserResponse(target.getId(),target.getName(),target.getEmail(),target.getRole(),target.isEnabled(),target.isVerified(),target.getCreatedAt());
    }

    @Transactional(readOnly=true)
    public AdminPageResponse<AdminVerificationRecord> verifications(String type,String status,String search,int page,int size) {
        VerificationStatus filter=status==null||status.isBlank()?null:parse(VerificationStatus.class,status,"status");
        page=Math.max(0,page); size=Math.min(Math.max(1,size),100);
        PageRequest pageable=PageRequest.of(page,size,Sort.by(Sort.Direction.DESC,"createdAt"));
        String kind=type==null?"ALL":type.toUpperCase(Locale.ROOT);
        if(!Set.of("ALL","HOSPITAL","BLOOD_BANK","DONOR").contains(kind)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"type must be HOSPITAL, BLOOD_BANK or DONOR");
        if(kind.equals("DONOR")) return page(donorProfiles(filter,search,pageable),this::donorRecord);
        if(kind.equals("HOSPITAL")) return page(hospitals(filter,search,pageable),this::hospitalRecord);
        if(kind.equals("BLOOD_BANK")) return page(banks(filter,search,pageable),this::bankRecord);
        int limit=Math.min((page+1)*size,5000); Pageable mergePage=PageRequest.of(0,limit,Sort.by(Sort.Direction.DESC,"createdAt"));
        Page<HospitalProfile> hp=hospitals(filter,search,mergePage);
        Page<BloodBankProfile> bp=banks(filter,search,mergePage);
        Page<DonorProfile> dp=donorProfiles(filter,search,mergePage);
        List<AdminVerificationRecord> all=new ArrayList<>(hp.getContent().stream().map(this::hospitalRecord).toList()); all.addAll(bp.getContent().stream().map(this::bankRecord).toList()); all.addAll(dp.getContent().stream().map(this::donorRecord).toList());
        all.sort(Comparator.comparing(AdminVerificationRecord::createdAt).reversed());
        int start=Math.min(page*size,all.size()), end=Math.min(start+size,all.size());
        long total=hp.getTotalElements()+bp.getTotalElements()+dp.getTotalElements();
        return new AdminPageResponse<>(all.subList(start,end),page,size,total,(int)Math.ceil((double)total/size));
    }
    private Page<DonorProfile> donorProfiles(VerificationStatus s,String search,Pageable p){Specification<DonorProfile> spec=Specification.where(null);if(s!=null)spec=spec.and((r,x,b)->b.equal(r.get("verificationStatus"),s));if(search!=null&&!search.isBlank()){String q="%"+search.trim().toLowerCase(Locale.ROOT)+"%";spec=spec.and((r,x,b)->b.or(b.like(b.lower(r.join("user").get("name")),q),b.like(b.lower(r.join("user").get("email")),q),b.like(b.lower(r.get("city")),q)));}return donors.findAll(spec,p);}
    private Page<HospitalProfile> hospitals(VerificationStatus s,String search,Pageable p){Specification<HospitalProfile> spec=Specification.where(null);if(s!=null)spec=spec.and((r,x,b)->b.equal(r.get("verificationStatus"),s));if(search!=null&&!search.isBlank()){String q="%"+search.trim().toLowerCase()+"%";spec=spec.and((r,x,b)->b.or(b.like(b.lower(r.get("hospitalName")),q),b.like(b.lower(r.get("registrationNumber")),q),b.like(b.lower(r.get("city")),q),b.like(b.lower(r.join("user").get("email")),q)));}return hospitals.findAll(spec,p);}
    private Page<BloodBankProfile> banks(VerificationStatus s,String search,Pageable p){Specification<BloodBankProfile> spec=Specification.where(null);if(s!=null)spec=spec.and((r,x,b)->b.equal(r.get("verificationStatus"),s));if(search!=null&&!search.isBlank()){String q="%"+search.trim().toLowerCase()+"%";spec=spec.and((r,x,b)->b.or(b.like(b.lower(r.get("name")),q),b.like(b.lower(r.get("registrationNumber")),q),b.like(b.lower(r.get("city")),q),b.like(b.lower(r.join("user").get("email")),q)));}return banks.findAll(spec,p);}
    private AdminVerificationRecord hospitalRecord(HospitalProfile x){return new AdminVerificationRecord(x.getId(),x.getUser().getId(),x.getHospitalName(),x.getUser().getEmail(),x.getRegistrationNumber(),x.getAddress(),x.getCity(),x.getVerificationStatus(),x.getRejectionReason(),x.getCreatedAt(),x.getVerifiedAt(),"HOSPITAL",null);}
    private AdminVerificationRecord bankRecord(BloodBankProfile x){return new AdminVerificationRecord(x.getId(),x.getUser().getId(),x.getName(),x.getUser().getEmail(),x.getRegistrationNumber(),x.getAddress(),x.getCity(),x.getVerificationStatus(),x.getRejectionReason(),x.getCreatedAt(),x.getVerifiedAt(),"BLOOD_BANK",null);}
    private AdminVerificationRecord donorRecord(DonorProfile x){return new AdminVerificationRecord(x.getId(),x.getUser().getId(),x.getUser().getName(),x.getUser().getEmail(),null,x.getAddress(),x.getCity(),x.getVerificationStatus(),x.getRejectionReason(),x.getCreatedAt(),null,"DONOR",x.getReviewRevision());}

    @Transactional
    public VerificationResponse decideVerification(String adminEmail,String type,UUID profileId,VerificationDecisionRequest input) {
        String decision=input.decision().trim().toUpperCase(Locale.ROOT); String reason=clean(input.reason());
        if(!decision.equals("APPROVE")&&!decision.equals("REJECT")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"decision must be APPROVE or REJECT");
        if(decision.equals("REJECT")&&(reason==null||reason.isBlank())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A rejection reason is required");
        VerificationResponse response;
        String entity;
        if(type.equalsIgnoreCase("HOSPITAL")) { response=decision.equals("APPROVE")?hospitalService.verify(profileId,reason):hospitalService.reject(profileId,reason); entity="HOSPITAL_PROFILE"; }
        else if(type.equalsIgnoreCase("BLOOD_BANK")) { response=decision.equals("APPROVE")?bankService.verify(profileId,reason):bankService.reject(profileId,reason); entity="BLOOD_BANK_PROFILE"; }
        else if(type.equalsIgnoreCase("DONOR")) {
            Long expectedRevision = input.expectedRevision();
            if (expectedRevision == null || expectedRevision < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive donor review revision is required");
            }
            donors.findAccountId(profileId).flatMap(users::findByIdForNotificationUpdate)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
            DonorProfile donor=donors.findByIdForUpdate(profileId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Donor profile not found"));
            if (donor.getReviewRevision() != expectedRevision) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The donor profile changed. Refresh and review the current details.");
            }
            if(donor.getVerificationStatus()!=VerificationStatus.PENDING) throw new ResponseStatusException(HttpStatus.CONFLICT,"Only pending donor profiles can be decided");
            if(decision.equals("APPROVE")) donor.approveVerification(); else donor.rejectVerification(reason);
            donor=donors.saveAndFlush(donor);
            notificationService.publish(donor.getUser(),"Donor verification updated",
                    decision.equals("APPROVE")?"Your donor profile has been approved. This is not a medical fitness assessment.":"Your donor profile was not approved. Review the reason and correct your profile before resubmitting: "+reason,
                    NotificationType.DONOR_VERIFICATION_STATUS_CHANGED,null,
                    "donor-verification-decision:"+donor.getId()+":"+donor.getReviewRevision());
            response=new VerificationResponse(donor.getId(),donor.getVerificationStatus()==VerificationStatus.APPROVED,null,donor.getVerificationStatus(),donor.getRejectionReason());
            entity="DONOR_PROFILE";
        } else throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"type must be HOSPITAL, BLOOD_BANK or DONOR");
        if (decision.equals("APPROVE")) {
            reason=null;
            if (!entity.equals("DONOR_PROFILE")) {
                var recipient = entity.equals("HOSPITAL_PROFILE")
                        ? hospitals.findById(profileId).orElseThrow().getUser()
                        : banks.findById(profileId).orElseThrow().getUser();
                notificationService.publish(recipient, "Organization profile approved",
                        "Your organization profile has been approved. Open Profile to see the updated status.",
                        NotificationType.ACCOUNT_LIFECYCLE_EVENT, null,
                        "organization-approved:" + profileId + ":" + response.verifiedAt());
            }
        }
        audit.record(adminEmail,"VERIFICATION_"+decision,entity,profileId.toString(),"SUCCESS",reason,null);
        return response;
    }

    @Transactional(readOnly=true)
    public AdminPageResponse<AdminRequestRecord> requests(String search,String group,String component,String urgency,String status,String hospital,int page,int size) {
        PageRequest pageable=PageRequest.of(Math.max(0,page),Math.min(Math.max(1,size),100),Sort.by(Sort.Direction.DESC,"createdAt"));
        Specification<com.raktsetu.entity.BloodRequest> spec=Specification.where(null);
        if(search!=null&&!search.isBlank()) spec=spec.and((r,x,b)->b.like(b.lower(r.get("requestCode")),"%"+search.trim().toLowerCase()+"%"));
        if(group!=null&&!group.isBlank()){BloodGroup v=parse(BloodGroup.class,group,"group");spec=spec.and((r,x,b)->b.equal(r.get("bloodGroup"),v));}
        if(component!=null&&!component.isBlank()){BloodRequestComponent v=parse(BloodRequestComponent.class,component,"component");spec=spec.and((r,x,b)->b.equal(r.get("component"),v));}
        if(urgency!=null&&!urgency.isBlank()){BloodRequestUrgency v=parse(BloodRequestUrgency.class,urgency,"urgency");spec=spec.and((r,x,b)->b.equal(r.get("urgency"),v));}
        if(status!=null&&!status.isBlank()){BloodRequestStatus v=parse(BloodRequestStatus.class,status,"status");spec=spec.and((r,x,b)->b.equal(r.get("status"),v));}
        if(hospital!=null&&!hospital.isBlank()) spec=spec.and((r,x,b)->b.like(b.lower(r.get("hospitalName")),"%"+hospital.trim().toLowerCase()+"%"));
        Page<com.raktsetu.entity.BloodRequest> found=requests.findAll(spec,pageable);
        Map<UUID,long[]> counts=new HashMap<>();
        if(!found.isEmpty()) for(Object[] row:contacts.countContactStatusesByRequestIds(found.getContent().stream().map(com.raktsetu.entity.BloodRequest::getId).toList())) {
            UUID id=(UUID)row[0]; DonorContactStatus st=(DonorContactStatus)row[1]; long n=((Number)row[2]).longValue(); long[] c=counts.computeIfAbsent(id,k->new long[3]); c[0]+=n; if(st==DonorContactStatus.ACCEPTED)c[1]=n; if(st==DonorContactStatus.COMPLETED)c[2]=n;
        }
        return page(found,r->{long[] c=counts.getOrDefault(r.getId(),new long[3]); return new AdminRequestRecord(r.getId(),r.getRequestCode(),r.getHospitalProfile().getId(),r.getHospitalName(),r.getCity(),r.getBloodGroup(),r.getComponent(),r.getUnits(),r.getUrgency(),r.getStatus(),r.getCreatedAt(),c[0],c[1],c[2]);});
    }

    @Transactional(readOnly=true)
    public AdminPageResponse<AdminDonationRecord> donations(String status,int page,int size) {
        DonorContactStatus filter=status==null||status.isBlank()?DonorContactStatus.COMPLETED:parse(DonorContactStatus.class,status,"status");
        PageRequest pageable=PageRequest.of(Math.max(0,page),Math.min(Math.max(1,size),100),Sort.by(Sort.Direction.DESC,"completedAt"));
        Page<DonorContactRequest> found=contacts.findAllByStatus(filter,pageable);
        return page(found,c->new AdminDonationRecord(c.getId(),c.getBloodRequest().getRequestCode(),c.getBloodRequest().getHospitalName(),c.getBloodRequest().getCity(),"Donor #"+c.getDonorProfile().getId().toString().substring(0,8),c.getStatus(),c.getCompletedAt()));
    }

    @Transactional(readOnly=true)
    public List<AdminDonorContactRecord> donorContacts(String requestCode) {
        var request=requests.findByRequestCode(requestCode).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Blood request not found"));
        return contacts.findAllByBloodRequest_IdOrderByCreatedAtDesc(request.getId()).stream()
            .map(c->new AdminDonorContactRecord(c.getId(),request.getRequestCode(),c.getStatus(),"Donor #"+c.getDonorProfile().getId().toString().substring(0,8),c.getCreatedAt(),c.getRespondedAt(),c.getCompletedAt())).toList();
    }

    @Transactional(readOnly=true)
    public Map<String,Object> analytics() {
        Map<String,Object> out=new LinkedHashMap<>(); Map<String,Long> donorGroups=new LinkedHashMap<>(),requestGroups=new LinkedHashMap<>();
        for(BloodGroup g:BloodGroup.values()){donorGroups.put(g.name(),donors.countByBloodGroup(g));requestGroups.put(g.name(),requests.countByBloodGroup(g));}
        out.put("donorsByBloodGroup",donorGroups);out.put("requestsByBloodGroup",requestGroups);
        List<Map<String,Object>> monthlyRequests=new ArrayList<>(),monthlyDonations=new ArrayList<>(),hospitalTrend=new ArrayList<>(),bankTrend=new ArrayList<>();
        YearMonth current=YearMonth.now();
        for(int i=11;i>=0;i--){YearMonth month=current.minusMonths(i); Instant from=month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant(),to=month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            monthlyRequests.add(Map.of("month",month.toString(),"count",requests.countByCreatedAtBetween(from,to)));
            monthlyDonations.add(Map.of("month",month.toString(),"count",contacts.countByStatusAndCompletedAtBetween(DonorContactStatus.COMPLETED,from,to)));
            hospitalTrend.add(Map.of("month",month.toString(),"count",hospitals.countByCreatedAtBetween(from,to)));
            bankTrend.add(Map.of("month",month.toString(),"count",banks.countByCreatedAtBetween(from,to)));
        }
        out.put("monthlyRequests",monthlyRequests);out.put("monthlyCompletedDonations",monthlyDonations);out.put("hospitalRegistrations",hospitalTrend);out.put("bloodBankRegistrations",bankTrend);
        out.put("emergencyRequests",requests.countByUrgency(BloodRequestUrgency.EMERGENCY));
        out.put("urgentRequests",requests.countByUrgency(BloodRequestUrgency.URGENT));
        out.put("routineRequests",requests.countByUrgency(BloodRequestUrgency.ROUTINE));
        long total=requests.count(),complete=contacts.countRequestsWithCompletedDonation();out.put("requestCompletionRate",total==0?0.0:Math.round(complete*10000.0/total)/100.0);
        out.put("availableDonors",donors.countByAvailability(DonorAvailability.AVAILABLE));out.put("unavailableDonors",donors.countByAvailability(DonorAvailability.UNAVAILABLE));
        out.put("hospitalsPending",hospitals.countByVerificationStatus(VerificationStatus.PENDING));out.put("hospitalsVerified",hospitals.countByVerificationStatus(VerificationStatus.APPROVED));out.put("bloodBanksPending",banks.countByVerificationStatus(VerificationStatus.PENDING));out.put("bloodBanksVerified",banks.countByVerificationStatus(VerificationStatus.APPROVED));
        return out;
    }

    private <S,T> AdminPageResponse<T> page(Page<S> p,java.util.function.Function<S,T> mapper){return new AdminPageResponse<>(p.getContent().stream().map(mapper).toList(),p.getNumber(),p.getSize(),p.getTotalElements(),p.getTotalPages());}
    private static String clean(String s){return s==null?null:s.trim().isEmpty()?null:s.trim();}
    private static <E extends Enum<E>> E parse(Class<E> cls,String value,String field){try{return Enum.valueOf(cls,value.trim().toUpperCase(Locale.ROOT));}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid "+field+" filter");}}
}
