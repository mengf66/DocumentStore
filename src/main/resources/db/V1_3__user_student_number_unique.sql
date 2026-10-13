-- Login name must be unique: register relies on uk_user_student_number to reject concurrent duplicates.
-- Fails if duplicates already exist. Check first:
--   SELECT student_number, COUNT(*) FROM `user` GROUP BY student_number HAVING COUNT(*) > 1;

DROP PROCEDURE IF EXISTS `sp_permission_v1_user_uk`;
DELIMITER $$
CREATE PROCEDURE `sp_permission_v1_user_uk`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;
  SELECT COUNT(*) INTO v_cnt
    FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'user'
     AND INDEX_NAME = 'uk_user_student_number';
  IF v_cnt = 0 THEN
    ALTER TABLE `user`
      ADD UNIQUE KEY `uk_user_student_number` (`student_number`);
  END IF;
END$$
DELIMITER ;
CALL `sp_permission_v1_user_uk`();
DROP PROCEDURE IF EXISTS `sp_permission_v1_user_uk`;
