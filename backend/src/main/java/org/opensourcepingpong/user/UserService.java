package org.opensourcepingpong.user;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.common.media.ImageTypes;
import org.opensourcepingpong.user.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class UserService {
    private static final String AVATAR_PATH = "/public/avatars/";
    private static final int MAX_AVATAR_BYTES = 3 * 1024 * 1024;
    private final UserRepository users; private final UserProfileRepository profiles;
    private final JdbcTemplate jdbc;
    public UserService(UserRepository users,UserProfileRepository profiles,JdbcTemplate jdbc){this.users=users;this.profiles=profiles;this.jdbc=jdbc;}
    public UserView me(UUID id){User user=user(id);UserProfile profile=profiles.findById(id).orElseThrow(()->notFound());return UserView.of(user,profile);}
    @Transactional public UserView update(UUID id, UpdateProfileRequest r) {
        User user = user(id);
        UserProfile profile = lockProfile(id);
        String avatar = r.avatarUrl() == null ? profile.getAvatarUrl() : r.avatarUrl().trim();
        if (avatar != null && avatar.startsWith(AVATAR_PATH) && !Objects.equals(avatar, profile.getAvatarUrl())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_AVATAR","请从相册选择头像");
        }
        return applyProfile(user, profile, r, avatar);
    }

    @Transactional(rollbackFor = IOException.class)
    public UserView updateWithAvatar(UUID id, UpdateProfileRequest r, MultipartFile file) throws IOException {
        if (file.getSize() < 12 || file.getSize() > MAX_AVATAR_BYTES) throw invalidAvatar();
        byte[] bytes = file.getBytes();
        String media = ImageTypes.detect(bytes), declared = file.getContentType();
        if (media == null || declared != null && !"application/octet-stream".equals(declared) && !media.equals(declared)) throw invalidAvatar();
        User user = user(id);
        UserProfile profile = lockProfile(id);
        UUID photoId = UUID.randomUUID();
        jdbc.update("""
            insert into user_avatars(user_id,id,media_type,content) values (?,?,?,?)
            on conflict(user_id) do update set id=excluded.id,media_type=excluded.media_type,content=excluded.content
            """, id,photoId,media,bytes);
        return applyProfile(user, profile, r, AVATAR_PATH + photoId);
    }

    AvatarImage publicAvatar(UUID id) {
        return jdbc.query("""
            select a.media_type,a.content from user_avatars a join user_profiles p on p.user_id=a.user_id
            where a.id=? and p.avatar_url=? and exists (
              select 1 from competition_active_members m where m.user_id=a.user_id and m.organization_id=?)
            """, (rs, i) -> new AvatarImage(rs.getString(1),rs.getBytes(2)), id,AVATAR_PATH + id,
            org.opensourcepingpong.organization.OrganizationScope.current().id()).stream().findFirst().orElse(null);
    }

    private UserProfile lockProfile(UUID id) {
        if (jdbc.queryForList("select user_id from user_profiles where user_id=? for update", id).isEmpty()) throw notFound();
        return profiles.findById(id).orElseThrow(UserService::notFound);
    }

    private static BusinessException invalidAvatar() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_AVATAR","请选择不超过 3 MB 的 JPG、PNG 或 WebP 图片");
    }

    private static UserView applyProfile(User user, UserProfile profile, UpdateProfileRequest r, String avatar) {
        // The current app edits public presentation only. Omitted legacy identity data stays intact.
        profile.update(r.nickname().trim(),
            r.realName() == null ? profile.getRealName() : r.realName(),
            avatar, r.college() == null ? profile.getCollege() : r.college(),
            r.major() == null ? profile.getMajor() : r.major(),
            r.grade() == null ? profile.getGrade() : r.grade(), r.bio());
        return UserView.of(user,profile);
    }

    record AvatarImage(String mediaType, byte[] content) {}
    public PublicUserView publicProfile(UUID id){UserProfile p=profiles.findById(id).orElseThrow(()->notFound());return new PublicUserView(id,p.getNickname(),p.getAvatarUrl());}
    private User user(UUID id){return users.findById(id).orElseThrow(()->notFound());} private static BusinessException notFound(){return new BusinessException(HttpStatus.NOT_FOUND,"USER_NOT_FOUND","用户不存在");}
    public record UpdateProfileRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String nickname,@jakarta.validation.constraints.Size(max=40) String realName,@jakarta.validation.constraints.Size(max=500) String avatarUrl,@jakarta.validation.constraints.Size(max=100) String college,@jakarta.validation.constraints.Size(max=100) String major,@jakarta.validation.constraints.Size(max=40) String grade,@jakarta.validation.constraints.Size(max=500) String bio){}
    public record UserView(UUID id,String account,String status,String nickname,String realName,String avatarUrl,String college,String major,String grade,String bio){static UserView of(User u,UserProfile p){return new UserView(u.getId(),u.getAccount(),u.getStatus().name(),p.getNickname(),p.getRealName(),p.getAvatarUrl(),p.getCollege(),p.getMajor(),p.getGrade(),p.getBio());}}
    public record PublicUserView(UUID id,String nickname,String avatarUrl){}
}
