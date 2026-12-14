package org.eea.lock.mapper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashMap;
import org.eea.interfaces.vo.lock.LockVO;
import org.eea.lock.persistence.domain.Lock;
import org.eea.mapper.IMapper;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Interface LockMapper.
 */
@Mapper(componentModel = "spring")
public abstract class LockMapper implements IMapper<Lock, LockVO> {

  /**
   * The Constant LOG_ERROR.
   */
  Logger LOG_ERROR = LoggerFactory.getLogger("error_logger");

  /**
   * Stores the lock criteria as plain JSON. It is an own instance, so no class names are ever read
   * from the stored data (no default typing), and whole numbers come back as Long, as the ids are.
   */
  private static final ObjectMapper JSON =
      new ObjectMapper().enable(DeserializationFeature.USE_LONG_FOR_INTS);

  /** The type of the lock criteria. */
  private static final TypeReference<HashMap<String, Object>> CRITERIA_TYPE =
      new TypeReference<HashMap<String, Object>>() {};


  /**
   * Entity to class.
   *
   * @param entity the entity
   *
   * @return the lock VO
   */
  @Mapping(target = "lockCriteria", ignore = true)
  @Override
  public abstract LockVO entityToClass(Lock entity);

  /**
   * Class to entity.
   *
   * @param model the model
   *
   * @return the lock
   */
  @Mapping(target = "lockCriteria", ignore = true)
  @Override
  public abstract Lock classToEntity(LockVO model);

  /**
   * Byte to hash map.
   *
   * @param lock the lock
   * @param lockVO the lock VO
   */
  @AfterMapping
  public void byteToHashMap(Lock lock, @MappingTarget LockVO lockVO) {
    try {
      lockVO.setLockCriteria(JSON.readValue(lock.getLockCriteria(), CRITERIA_TYPE));
    } catch (IOException e) {
      // criteria that are not JSON (e.g. of a lock stored before this format) are left empty
      lockVO.setLockCriteria(new HashMap<>());
      LOG_ERROR.error("Error in afterMapping byteToHashMap from LockMapper. Message {}:",
          e.getMessage());
    }
  }

  /**
   * Hash map to byte.
   *
   * @param lockVO the lock VO
   * @param lock the lock
   */
  @AfterMapping
  public void hashMapToByte(LockVO lockVO, @MappingTarget Lock lock) {
    try {
      lock.setLockCriteria(JSON.writeValueAsBytes(lockVO.getLockCriteria()));
    } catch (IOException e) {
      LOG_ERROR.error("Error in afterMapping hashMapToByte from LockMapper. Message {}:",
          e.getMessage());
    }
  }
}
