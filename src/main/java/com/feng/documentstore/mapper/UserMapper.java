package com.feng.documentstore.mapper;

import com.feng.documentstore.model.domain.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
* @author Lenovo
* @description 针对表【user】的数据库操作Mapper
* @createDate 2026-01-29 21:46:34
* @Entity com.feng.documentstore.model.dao.User
*/
public interface UserMapper extends BaseMapper<User> {

    /** Invalidates every JWT issued to this user. */
    @Update("UPDATE `user` SET `token_version` = COALESCE(`token_version`, 0) + 1, `update_time` = NOW() WHERE `id` = #{userId}")
    int bumpTokenVersion(@Param("userId") Long userId);

    /** New hash and token_version bump in one statement, so old sessions die with the old password. */
    @Update("UPDATE `user` SET `password` = #{passwordHash}, `token_version` = COALESCE(`token_version`, 0) + 1, "
            + "`update_time` = NOW() WHERE `id` = #{userId}")
    int updatePasswordAndBumpTokenVersion(@Param("userId") Long userId, @Param("passwordHash") String passwordHash);
}




